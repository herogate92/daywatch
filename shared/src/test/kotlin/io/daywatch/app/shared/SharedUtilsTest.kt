package io.daywatch.app.shared

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class SharedUtilsTest {

    @Test
    fun wavHeaderAndDurationAreValid() {
        val tmp = File.createTempFile("daywatch_test", ".wav")
        try {
            RandomAccessFile(tmp, "rw").use { raf ->
                WavUtils.writePlaceholderHeader(raf)
                // Write 1 second of 16kHz 16-bit mono silence (32000 bytes)
                raf.write(ByteArray(32_000))
            }
            WavUtils.finalizeWavHeader(tmp)
            val durationMs = WavUtils.estimateDurationMs(tmp)
            assertEquals(1000L, durationMs)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun dbFsReflectsSignalAmplitude() {
        val silence = ShortArray(160) { 0 }
        val loud = ShortArray(160) { 16000 }
        assertTrue(WavUtils.computeDbFs(silence, silence.size) < -80.0)
        assertTrue(WavUtils.computeDbFs(loud, loud.size) > -15.0)
    }

    @Test
    fun chunkMetadataRoundTrips() {
        val meta = RecordingChunkMeta(
            chunkId = "c1",
            sessionId = "s1",
            chunkIndex = 0,
            startedAtEpochMs = 1000L,
            endedAtEpochMs = 5000L,
            durationMs = 4000L,
            avgHeartRateBpm = 72
        )
        val encoded = Json.encodeToString(meta)
        val decoded = Json.decodeFromString<RecordingChunkMeta>(encoded)
        assertEquals(meta, decoded)
    }

    @Test
    fun metadataFromAnOlderWatchIsReadAsWav() {
        val old = """{"chunkId":"c1","sessionId":"s1","chunkIndex":0,"startedAtEpochMs":1,"endedAtEpochMs":2,"durationMs":1}"""
        val decoded = Json.decodeFromString<RecordingChunkMeta>(old)
        assertEquals(DaywatchProtocol.AUDIO_FORMAT_WAV, decoded.audioFormat)
        assertEquals(0L, decoded.audioBytes)

        val compressed = decoded.copy(audioFormat = DaywatchProtocol.AUDIO_FORMAT_M4A, audioBytes = 1234L)
        assertEquals(compressed, Json.decodeFromString<RecordingChunkMeta>(Json.encodeToString(compressed)))
    }
}
