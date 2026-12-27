package io.daywatch.app.domain

import io.daywatch.app.domain.Onboarding.WatchSetup
import io.daywatch.app.wear.ConnectedWatchInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {

    @Test
    fun guideIsShownOnlyOnATrueFirstRun() {
        assertFalse(Onboarding.isDone(savedFlag = null, hasSettings = false, hasRecords = false))
        assertTrue(Onboarding.isDone(savedFlag = null, hasSettings = true, hasRecords = false))
        assertTrue(Onboarding.isDone(savedFlag = null, hasSettings = false, hasRecords = true))
    }

    @Test
    fun anInterruptedGuideComesBack() {
        // A model picked in the guide and the sample records exist by now
        assertFalse(Onboarding.isDone(savedFlag = false, hasSettings = true, hasRecords = true))
        assertTrue(Onboarding.isDone(savedFlag = true, hasSettings = false, hasRecords = false))
    }

    @Test
    fun watchNeedsTheWatchApp() {
        val watch = ConnectedWatchInfo(nodeId = "n", displayName = "Watch", isNearby = true)
        assertEquals(WatchSetup.NO_WATCH, Onboarding.watchSetup(null))
        assertEquals(WatchSetup.APP_MISSING, Onboarding.watchSetup(watch))
        assertEquals(WatchSetup.READY, Onboarding.watchSetup(watch.copy(isWatchAppInstalled = true)))
    }

    @Test
    fun modelNeedsSpareSpace() {
        val model = 1_000_000_000L
        assertFalse(Onboarding.hasSpaceFor(freeBytes = model + 1L, modelBytes = model))
        assertTrue(Onboarding.hasSpaceFor(freeBytes = model * 2, modelBytes = model))
    }

    @Test
    fun percentStaysInRange() {
        assertEquals(0, Onboarding.percent(10L, 0L))
        assertEquals(50, Onboarding.percent(1_240_915_968L, 2_481_831_936L))
        assertEquals(100, Onboarding.percent(11L, 10L))
    }
}
