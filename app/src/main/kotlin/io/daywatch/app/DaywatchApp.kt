package io.daywatch.app

import android.app.Application
import io.daywatch.app.data.db.DaywatchDatabase
import io.daywatch.app.data.settings.SettingsRepository

class DaywatchApp : Application() {
    val database: DaywatchDatabase by lazy { DaywatchDatabase.getInstance(this) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
}
