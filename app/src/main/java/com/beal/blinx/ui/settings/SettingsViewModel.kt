package com.beal.blinx.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.beal.blinx.BlinxApplication
import com.beal.blinx.settings.BlinxSettings
import com.beal.blinx.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val repository: SettingsRepository) : ViewModel() {

    /** Null until the first read from disk completes, so the UI never flashes defaults. */
    val settings: StateFlow<BlinxSettings?> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(transform: (BlinxSettings) -> BlinxSettings) {
        viewModelScope.launch { repository.update(transform) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                SettingsViewModel((this[APPLICATION_KEY] as BlinxApplication).settingsRepository)
            }
        }
    }
}
