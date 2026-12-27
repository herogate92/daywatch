package io.daywatch.app.shared

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Converts between the 16kHz mono WAV used for recording and transcription and the AAC (.m4a)
 * used for sending and keeping recordings.
 *
 * All calls block until the whole file is converted, so never call them from the capture loop.
 */
object AacTranscoder {
    const val BIT_RATE = 32_000

    private const val WAV_HEADER_BYTES = 44L
    private const val TIMEOUT_US = 10_000L
    private const val STALL_LIMIT_MS = 10_000L

    /** Encodes [wav] into [target]. Throws if the codec fails or the result does not cover the recording. */
    fun encodeWavToM4a(wav: File, target: File) {
        val sampleRate = DaywatchProtocol.SAMPLE_RATE_HZ
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, DaywatchProtocol.CHANNEL_COUNT
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val output = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            var track = -1

            BufferedInputStream(wav.inputStream(), 64 * 1024).use { input ->
                skipFully(input, WAV_HEADER_BYTES)
                val info = MediaCodec.BufferInfo()
                var samplesQueued = 0L
                var inputDone = false
                var outputDone = false
                var lastProgress = System.currentTimeMillis()

                while (!outputDone) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(0L)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index) ?: error("No encoder input buffer")
                            val chunk = ByteArray(buffer.remaining() and 1.inv())
                            val read = readUpTo(input, chunk) and 1.inv()
                            val timeUs = samplesQueued * 1_000_000L / sampleRate
                            if (read > 0) {
                                buffer.put(chunk, 0, read)
                                codec.queueInputBuffer(index, 0, read, timeUs, 0)
                                samplesQueued += read / 2
                            } else {
                                codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                            lastProgress = System.currentTimeMillis()
                        }
                    }

                    // Only wait here: waiting for free input as well would stall every step
                    val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = output.addTrack(codec.outputFormat)
                        output.start()
                        muxerStarted = true
                    } else if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index) ?: error("No encoder output buffer")
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && info.size > 0) {
                            check(muxerStarted) { "Encoder produced audio before its format" }
                            output.writeSampleData(track, buffer, info)
                        }
                        outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(index, false)
                        lastProgress = System.currentTimeMillis()
                    }
                    check(System.currentTimeMillis() - lastProgress < STALL_LIMIT_MS) { "AAC encoder stalled" }
                }
            }
            // stop() writes the index that makes the file playable, so its failure must not be swallowed
            check(muxerStarted) { "Encoder produced no audio" }
            muxerStarted = false
            output.stop()
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

        val expectedMs = WavUtils.estimateDurationMs(wav)
        val actualMs = durationMs(target)
        check(actualMs >= expectedMs - 300L) { "Encoded audio is too short: $actualMs of $expectedMs ms" }
    }

    /** Decodes [source] into a 16kHz mono 16-bit WAV that the speech models can read. */
    fun decodeToWav(source: File, wav: File) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val track = audioTrack(extractor) ?: error("No audio track")
            extractor.selectTrack(track)
            val inputFormat = extractor.getTrackFormat(track)
            requireSpeechFormat(inputFormat)
            val decoder = MediaCodec.createDecoderByType(
                inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Unknown audio type")
            )
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            BufferedOutputStream(FileOutputStream(wav), 64 * 1024).use { out ->
                out.write(WavUtils.createHeaderBytes(0L))
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var lastProgress = System.currentTimeMillis()

                while (!outputDone) {
                    if (!inputDone) {
                        val index = decoder.dequeueInputBuffer(0L)
                        if (index >= 0) {
                            val buffer = decoder.getInputBuffer(index) ?: error("No decoder input buffer")
                            val size = extractor.readSampleData(buffer, 0)
                            if (size >= 0) {
                                decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            } else {
                                decoder.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                            lastProgress = System.currentTimeMillis()
                        }
                    }

                    val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        requireSpeechFormat(decoder.outputFormat)
                    } else if (index >= 0) {
                        if (info.size > 0) {
                            val buffer = decoder.getOutputBuffer(index) ?: error("No decoder output buffer")
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val pcm = ByteArray(info.size)
                            buffer.get(pcm)
                            out.write(pcm)
                        }
                        outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        decoder.releaseOutputBuffer(index, false)
                        lastProgress = System.currentTimeMillis()
                    }
                    check(System.currentTimeMillis() - lastProgress < STALL_LIMIT_MS) { "AAC decoder stalled" }
                }
            }
            WavUtils.finalizeWavHeader(wav)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** Length of a compressed recording, or 0 when it cannot be read. */
    fun durationMs(file: File): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val track = audioTrack(extractor) ?: return 0L
            val format = extractor.getTrackFormat(track)
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
        } catch (_: Exception) {
            0L
        } finally {
            extractor.release()
        }
    }

    private fun audioTrack(extractor: MediaExtractor): Int? =
        (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }

    private fun requireSpeechFormat(format: MediaFormat) {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        check(rate == DaywatchProtocol.SAMPLE_RATE_HZ && channels == DaywatchProtocol.CHANNEL_COUNT) {
            "Unexpected audio format: $rate Hz, $channels channels"
        }
        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            check(format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT) {
                "Unexpected PCM encoding"
            }
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped <= 0) return
            left -= skipped
        }
    }

    /** Fills [target] unless the stream ends first, so a sample is never split between two reads. */
    private fun readUpTo(input: InputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val read = input.read(target, total, target.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }
}
