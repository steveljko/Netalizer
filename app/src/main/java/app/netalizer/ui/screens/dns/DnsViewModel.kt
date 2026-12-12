package app.netalizer.ui.screens.dns

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.netalizer.core.error.NetError
import app.netalizer.core.error.UiError
import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv6
import app.netalizer.core.validation.HostError
import app.netalizer.core.validation.HostValidation
import app.netalizer.core.validation.InputValidator
import app.netalizer.data.history.HistoryRepository
import app.netalizer.data.network.NetworkInfoRepository
import app.netalizer.tools.dns.DnsClient
import app.netalizer.tools.dns.DnsRecordType
import app.netalizer.tools.dns.DnsResult
import app.netalizer.tools.dns.ResolverChoice
import app.netalizer.ui.navigation.DnsLookupRoute
import app.netalizer.ui.navigation.Tool
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DnsUiState(
    val name: String = "",
    val nameError: HostError? = null,
    val type: DnsRecordType = DnsRecordType.A,
    val resolver: ResolverChoice = ResolverChoice.SYSTEM,
    val customResolver: String = "",
    val customResolverInvalid: Boolean = false,
    val systemResolver: String? = null,
    val running: Boolean = false,
    val result: DnsResult? = null,
    val error: UiError? = null,
)

@HiltViewModel
class DnsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val client: DnsClient,
    private val network: NetworkInfoRepository,
    private val history: HistoryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        DnsUiState(
            name = savedStateHandle.toRoute<DnsLookupRoute>().host.orEmpty(),
            systemResolver = network.currentSnapshot().dnsServers.firstOrNull(),
        ).let { s ->
            // An IP sent from another tool most likely wants a reverse lookup.
            if (Ipv4.isValid(s.name) || Ipv6.isValid(s.name)) s.copy(type = DnsRecordType.PTR) else s
        },
    )
    val state: StateFlow<DnsUiState> = _state.asStateFlow()
    val recentHosts = history.recentHosts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    fun onNameChange(v: String) = _state.update { it.copy(name = v, nameError = null) }
    fun onTypeChange(t: DnsRecordType) = _state.update { it.copy(type = t) }
    fun onResolverChange(r: ResolverChoice) = _state.update {
        it.copy(resolver = r, systemResolver = network.currentSnapshot().dnsServers.firstOrNull())
    }
    fun onCustomResolverChange(v: String) = _state.update { it.copy(customResolver = v.trim(), customResolverInvalid = false) }
    fun errorShown() = _state.update { it.copy(error = null) }

    fun lookup() {
        val s = _state.value
        val name = when (val v = InputValidator.validateHost(s.name)) {
            is HostValidation.Invalid -> { _state.update { it.copy(nameError = v.error) }; return }
            is HostValidation.Valid -> v.host
        }
        val server = when (s.resolver) {
            ResolverChoice.SYSTEM -> network.currentSnapshot().dnsServers.firstOrNull()
                ?: run { _state.update { it.copy(error = UiError(NetError.NO_NETWORK, null)) }; return }
            ResolverChoice.CUSTOM -> s.customResolver.takeIf { Ipv4.isValid(it) || Ipv6.isValid(it) }
                ?: run { _state.update { it.copy(customResolverInvalid = true) }; return }
            else -> s.resolver.address!!
        }
        if (!network.isOnline()) { _state.update { it.copy(error = UiError(NetError.NO_NETWORK)) }; return }
        job?.cancel()
        _state.update { it.copy(name = name, running = true, error = null) }
        job = viewModelScope.launch {
            history.rememberHost(name)
            try {
                val result = client.query(name, s.type, server)
                _state.update { it.copy(result = result, type = result.type) }
                launch {
                    val answers = result.records.count { it.section == "ANSWER" }
                    history.record(Tool.DNS, "$name ${result.type}", "${result.rcode}, $answers answers, ${result.queryTimeMs} ms via $server", result.raw)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = UiError.from(e)) }
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }
}
