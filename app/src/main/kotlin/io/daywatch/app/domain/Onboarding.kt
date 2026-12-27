package io.daywatch.app.domain

import io.daywatch.app.wear.ConnectedWatchInfo

/** Decisions behind the first-run guide, kept apart from its screen so they can be tested. */
object Onboarding {

    enum class WatchSetup { NO_WATCH, APP_MISSING, READY }

    /** Unpacking and Android itself need room beyond the model file. */
    private const val SPACE_MARGIN_BYTES = 500L * 1024L * 1024L

    /**
     * Whether the guide can be skipped. Someone who used the app before the guide existed has no
     * [savedFlag], but does have settings or records.
     */
    fun isDone(savedFlag: Boolean?, hasSettings: Boolean, hasRecords: Boolean): Boolean =
        savedFlag ?: (hasSettings || hasRecords)

    fun watchSetup(watch: ConnectedWatchInfo?): WatchSetup = when {
        watch == null -> WatchSetup.NO_WATCH
        !watch.isWatchAppInstalled -> WatchSetup.APP_MISSING
        else -> WatchSetup.READY
    }

    fun hasSpaceFor(freeBytes: Long, modelBytes: Long): Boolean =
        freeBytes >= modelBytes + SPACE_MARGIN_BYTES

    fun percent(downloadedBytes: Long, totalBytes: Long): Int =
        if (totalBytes <= 0L) 0 else (downloadedBytes * 100L / totalBytes).toInt().coerceIn(0, 100)
}
