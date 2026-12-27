package io.daywatch.app.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    /**
     * On a first run the screen starts reading the settings while the app saves its first value.
     * DataStore before 1.3.0 lost that value for the screen in about one of eight runs, which left it blank.
     */
    @Test
    fun aScreenThatStartsReadingDuringASaveSeesTheSavedValue() = runBlocking {
        val done = booleanPreferencesKey("onboarding_done")
        val missed = (1..200).count { run ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "$run.preferences_pb") }
            repeat(2) { scope.launch(Dispatchers.Default) { store.data.collect { } } }
            val screen = scope.launch(Dispatchers.Default) { store.data.first { it[done] != null } }
            store.edit { it[done] = false }
            val seen = withTimeoutOrNull(2_000L) { screen.join() } != null
            scope.cancel()
            !seen
        }
        assertEquals(0, missed)
    }
}
