package com.beal.blinx.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Non-secret app settings. Key material will NOT live here (see phase 5). */
class SettingsRepository(context: Context) {
    private val dataStore = context.settingsDataStore

    val settings: Flow<BlinxSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }

    suspend fun update(transform: (BlinxSettings) -> BlinxSettings) {
        dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings()).normalized()
            prefs[Keys.ERROR_CORRECTION] = updated.errorCorrection.name
            prefs[Keys.CHUNK_SIZE] = updated.chunkSizeBytes
            prefs[Keys.FPS] = updated.framesPerSecond
            prefs[Keys.MAX_FILE_SIZE] = updated.maxFileSizeBytes
            prefs[Keys.SECURE_DISPLAY] = updated.secureDisplay
        }
    }

    private fun Preferences.toSettings(): BlinxSettings {
        val defaults = BlinxSettings()
        return BlinxSettings(
            errorCorrection = this[Keys.ERROR_CORRECTION]
                ?.let { name -> QrErrorCorrection.entries.find { it.name == name } }
                ?: defaults.errorCorrection,
            chunkSizeBytes = this[Keys.CHUNK_SIZE] ?: defaults.chunkSizeBytes,
            framesPerSecond = this[Keys.FPS] ?: defaults.framesPerSecond,
            maxFileSizeBytes = this[Keys.MAX_FILE_SIZE] ?: defaults.maxFileSizeBytes,
            secureDisplay = this[Keys.SECURE_DISPLAY] ?: defaults.secureDisplay,
        ).normalized()
    }

    private object Keys {
        val ERROR_CORRECTION = stringPreferencesKey("qr_error_correction")
        val CHUNK_SIZE = intPreferencesKey("chunk_size_bytes")
        val FPS = intPreferencesKey("frames_per_second")
        val MAX_FILE_SIZE = longPreferencesKey("max_file_size_bytes")
        val SECURE_DISPLAY = booleanPreferencesKey("secure_display")
    }
}
