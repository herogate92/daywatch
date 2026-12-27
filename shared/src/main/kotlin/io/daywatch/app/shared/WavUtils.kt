package io.daywatch.app.shared

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * RIFF WAV utilities and PCM energy computation shared across watch & phone modules.
 */
object WavUtils {
    private const val WAV_HEADER_SIZE = 44

    fun createHeaderBytes(
        pcmDataSize: Long,
        sampleRate: Int = DaywatchProtocol.SAMPLE_RATE_HZ,
        channels: Int = DaywatchProtocol.CHANNEL_COUNT,
        bitsPerSample: Int = DaywatchProtocol.BITS_PER_SAMPLE
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcmDataSize + 36

        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(totalDataLen.toInt())
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // PCM subchunk size
        buffer.putShort(1) // PCM format
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(bitsPerSample.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(pcmDataSize.toInt())
        return buffer.array()
    }

    fun writePlaceholderHeader(raf: RandomAccessFile) {
        raf.seek(0)
        raf.write(createHeaderBytes(0L))
    }

    fun finalizeWavHeader(file: File) {
        if (!file.exists() || file.length() < WAV_HEADER_SIZE) return
        val pcmSize = (file.length() - WAV_HEADER_SIZE).coerceAtLeast(0L)
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(createHeaderBytes(pcmSize))
        }
    }

    /**
     * Computes RMS dBFS in [-90.0, 0.0] for 16-bit little-endian mono PCM samples.
     */
    fun computeDbFs(samples: ShortArray, count: Int): Double {
        if (count <= 0) return -90.0
        var sumSquares = 0.0
        for (i in 0 until count) {
            val normalized = samples[i] / 32768.0
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / count)
        return if (rms <= 1e-6) -90.0 else (20.0 * log10(rms)).coerceIn(-90.0, 0.0)
    }

    /**
     * Estimates WAV duration in milliseconds from file length assuming 16kHz 16-bit mono.
     */
    fun estimateDurationMs(wavFile: File, sampleRate: Int = DaywatchProtocol.SAMPLE_RATE_HZ): Long {
        if (!wavFile.exists() || wavFile.length() <= WAV_HEADER_SIZE) return 0L
        val pcmBytes = wavFile.length() - WAV_HEADER_SIZE
        val bytesPerSecond = sampleRate * DaywatchProtocol.CHANNEL_COUNT * (DaywatchProtocol.BITS_PER_SAMPLE / 8)
        return (pcmBytes * 1000L) / bytesPerSecond
    }
}
