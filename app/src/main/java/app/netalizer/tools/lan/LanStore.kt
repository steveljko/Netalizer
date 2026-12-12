package app.netalizer.tools.lan

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Last scan's devices, shared by the device list and the device detail screen. */
@Singleton
class LanStore @Inject constructor() {
    private val _devices = MutableStateFlow<Map<String, LanDevice>>(emptyMap())
    val devices: StateFlow<Map<String, LanDevice>> = _devices.asStateFlow()

    private val mdns = mutableMapOf<String, MutableList<MdnsService>>()

    fun clear() {
        synchronized(mdns) { mdns.clear() }
        _devices.value = emptyMap()
    }

    fun put(device: LanDevice) = _devices.update { map ->
        val merged = withMdns(map[device.ip]?.let { mergeDevice(it, device) } ?: device)
        map + (device.ip to merged)
    }

    fun addMdns(service: MdnsService) {
        synchronized(mdns) { mdns.getOrPut(service.ip) { mutableListOf() }.add(service) }
        // mDNS can reveal hosts the sweep missed (e.g. phones that drop all TCP probes).
        _devices.update { map ->
            val existing = map[service.ip] ?: return@update map
            map + (service.ip to withMdns(existing))
        }
    }

    /** mDNS answers for hosts the sweep didn't find; added as devices when the sweep ends. */
    fun mdnsOnlyIps(): Set<String> = synchronized(mdns) { mdns.keys - _devices.value.keys }

    private fun withMdns(d: LanDevice): LanDevice {
        val services = synchronized(mdns) { mdns[d.ip]?.toList() }.orEmpty()
        if (services.isEmpty()) return d
        val preferred = services.firstOrNull { it.friendlyName != null } ?: services.first()
        return d.copy(
            mdnsName = preferred.friendlyName ?: preferred.instanceName,
            mdnsServices = services.map { it.type }.distinct().sorted(),
            model = services.firstNotNullOfOrNull { it.model } ?: d.model,
        )
    }

    private fun mergeDevice(old: LanDevice, new: LanDevice) = new.copy(
        rttMs = new.rttMs ?: old.rttMs,
        detectedBy = new.detectedBy ?: old.detectedBy,
        openPorts = (old.openPorts + new.openPorts).distinct().sorted(),
        hostname = new.hostname ?: old.hostname,
        netbiosName = new.netbiosName ?: old.netbiosName,
        netbiosGroup = new.netbiosGroup ?: old.netbiosGroup,
        mac = new.mac ?: old.mac,
        vendor = new.vendor ?: old.vendor,
    )
}
