package io.daywatch.app.shared

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Needs a real device because the AAC codec is part of Android. */
@RunWith(AndroidJUnit4::class)
class AacTranscoderTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "aac_test").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun threeMinuteChunkSurvivesTheRoundTrip() {
        val samples = voiceLikeSamples(seconds = 180)
        val wav = writeWav(File(dir, "in.wav"), samples)
        val m4a = File(dir, "out.m4a")
        val back = File(dir, "back.wav")

        val t0 = System.currentTimeMillis()
        AacTranscoder.encodeWavToM4a(wav, m4a)
        val t1 = System.currentTimeMillis()
        AacTranscoder.decodeToWav(m4a, back)
        val t2 = System.currentTimeMillis()

        val decoded = readWav(back)
        val shiftMs = bestShiftMs(envelope(samples), envelope(decoded))
        Log.i(
            "AacTranscoderTest",
            "wav=${wav.length()} m4a=${m4a.length()} encode=${t1 - t0}ms decode=${t2 - t1}ms " +
                "durationMs=${WavUtils.estimateDurationMs(back)} shiftMs=$shiftMs rms=${rms(samples)}/${rms(decoded)}"
        )

        assertTrue("compressed to ${m4a.length()} of ${wav.length()}", m4a.length() * 5 < wav.length())
        assertTrue(abs(WavUtils.estimateDurationMs(back) - 180_000L) <= 300L)
        // Sentence timestamps come from the decoded audio, so it must not drift from the original
        assertTrue("shifted by $shiftMs ms", abs(shiftMs) <= 150)
        assertEquals(1.0, rms(decoded) / rms(samples), 0.15)
    }

    @Test
    fun damagedFileIsRejected() {
        val wav = writeWav(File(dir, "in.wav"), voiceLikeSamples(seconds = 5))
        val m4a = File(dir, "out.m4a")
        AacTranscoder.encodeWavToM4a(wav, m4a)
        val cut = File(dir, "cut.m4a").apply { writeBytes(m4a.readBytes().copyOf((m4a.length() / 2).toInt())) }

        assertEquals(0L, AacTranscoder.durationMs(cut))
        assertThrows(Exception::class.java) { AacTranscoder.decodeToWav(cut, File(dir, "back.wav")) }
    }

    /** Harmonics of a 140Hz voice, switched on and off in uneven bursts like speech. */
    private fun voiceLikeSamples(seconds: Int): ShortArray {
        val rate = DaywatchProtocol.SAMPLE_RATE_HZ
        val period = DoubleArray(rate / 10) { i -> (1..8).sumOf { h -> sin(2 * PI * 140 * h * i / rate) / h } }
        return ShortArray(seconds * rate) { i ->
            val t = i.toDouble() / rate
            val talking = sin(2 * PI * 0.37 * t) + sin(2 * PI * 0.91 * t) > 0
            if (talking) (period[i % period.size] * 5000).toInt().toShort() else 0
        }
    }

    private fun writeWav(file: File, samples: ShortArray): File {
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putShort(it) }
        file.outputStream().use {
            it.write(WavUtils.createHeaderBytes(samples.size * 2L))
            it.write(bytes.array())
        }
        return file
    }

    private fun readWav(file: File): ShortArray {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray((bytes.size - 44) / 2) { buffer.short }
    }

    /** Average level per 10ms. */
    private fun envelope(samples: ShortArray): DoubleArray {
        val step = DaywatchProtocol.SAMPLE_RATE_HZ / 100
        return DoubleArray(samples.size / step) { f ->
            (0 until step).sumOf { abs(samples[f * step + it].toInt()) }.toDouble() / step
        }
    }

    private fun bestShiftMs(a: DoubleArray, b: DoubleArray): Int {
        val meanA = a.average()
        val meanB = b.average()
        return (-50..50).maxByOrNull { shift ->
            var sum = 0.0
            for (i in 100 until minOf(a.size, b.size) - 100) sum += (a[i] - meanA) * (b[i + shift] - meanB)
            sum
        }!! * 10
    }

    private fun rms(samples: ShortArray): Double = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)
}
