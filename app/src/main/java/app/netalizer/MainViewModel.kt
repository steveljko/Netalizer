package app.netalizer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.data.settings.SettingsRepository
import app.netalizer.data.settings.UserSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(repository: SettingsRepository) : ViewModel() {
    /** Theme inputs for the whole app; null until loaded so we never flash the wrong theme. */
    val settings: StateFlow<UserSettings?> = repository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
