package app.netalizer.ui.screens.info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.netalizer.core.error.UiError
import app.netalizer.data.network.CellularInfo
import app.netalizer.data.network.CellularRepository
import app.netalizer.data.network.ExternalIpRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.data.network.NetworkSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ExternalIpState {
    data object Idle : ExternalIpState
    data object Loading : ExternalIpState
    data class Loaded(val ipv4: String?, val ipv6: String?) : ExternalIpState
    data class Failed(val error: UiError) : ExternalIpState
}

data class InfoUiState(
    val network: NetworkSnapshot = NetworkSnapshot.Disconnected,
    val cellular: CellularInfo? = null,
    val hasTelephony: Boolean = false,
    val external: ExternalIpState = ExternalIpState.Idle,
)

@HiltViewModel
class InfoViewModel @Inject constructor(
    networkRepository: NetworkInfoRepository,
    private val cellularRepository: CellularRepository,
    private val externalIpRepository: ExternalIpRepository,
) : ViewModel() {

    private val external = MutableStateFlow<ExternalIpState>(ExternalIpState.Idle)
    private val permissionTick = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val cellular = permissionTick.flatMapLatest {
        if (cellularRepository.hasTelephony) cellularRepository.observe() else flowOf(null)
    }

    val state: StateFlow<InfoUiState> = combine(networkRepository.snapshot, cellular, external) { net, cell, ext ->
        InfoUiState(net, cell, cellularRepository.hasTelephony, ext)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InfoUiState(networkRepository.currentSnapshot()))

    /** Re-subscribe after the phone-state permission changes. */
    fun onPermissionResult() = permissionTick.update { it + 1 }

    fun lookupExternalIp() {
        if (external.value == ExternalIpState.Loading) return
        external.value = ExternalIpState.Loading
        viewModelScope.launch {
            val r = externalIpRepository.fetch()
            external.value = if (r.ipv4.isFailure && r.ipv6.isFailure) {
                ExternalIpState.Failed(UiError.from(r.ipv4.exceptionOrNull()!!))
            } else {
                ExternalIpState.Loaded(r.ipv4.getOrNull(), r.ipv6.getOrNull())
            }
        }
    }
}
