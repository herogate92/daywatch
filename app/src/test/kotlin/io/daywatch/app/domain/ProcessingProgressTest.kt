package io.daywatch.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProcessingProgressTest {

    private val queued = ProcessingItem(isRunning = false)

    @Test
    fun nothingIsShownWithoutWork() = assertNull(ProcessingOverview.of(emptyList()))

    @Test
    fun theFurthestRecordingIsShownAndTheOthersWait() {
        val overview = ProcessingOverview.of(
            listOf(
                queued,
                ProcessingItem(isRunning = true, step = ProcessingStep.PREPARING),
                ProcessingItem(isRunning = true, step = ProcessingStep.TRANSCRIBING, percent = 40)
            )
        )!!
        assertEquals(ProcessingStep.TRANSCRIBING.label, overview.label)
        assertEquals(40, overview.percent)
        assertEquals(2, overview.waitingCount)
    }

    @Test
    fun aQueueThatHasNotStartedSaysSo() {
        val overview = ProcessingOverview.of(listOf(queued, queued))!!
        assertEquals("정리할 차례를 기다리는 중", overview.label)
        assertNull(overview.percent)
        assertEquals(2, overview.waitingCount)
    }

    @Test
    fun workThatJustStartedHasALabel() {
        val overview = ProcessingOverview.of(listOf(ProcessingItem(isRunning = true)))!!
        assertEquals(ProcessingStep.PREPARING.label, overview.label)
        assertEquals(0, overview.waitingCount)
    }
}
