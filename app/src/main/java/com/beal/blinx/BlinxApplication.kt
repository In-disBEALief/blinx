package com.beal.blinx

import android.app.Application
import com.beal.blinx.settings.SettingsRepository

class BlinxApplication : Application() {
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
}
