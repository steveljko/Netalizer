package app.netalizer.core.error

import androidx.annotation.StringRes
import app.netalizer.R
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.TimeoutCancellationException

/** User-facing error categories, shared by every tool. */
enum class NetError(@param:StringRes val message: Int) {
    NO_NETWORK(R.string.error_no_network),
    UNKNOWN_HOST(R.string.error_unknown_host),
    UNREACHABLE(R.string.error_unreachable),
    TIMEOUT(R.string.error_timeout),
    PERMISSION_DENIED(R.string.error_permission_denied),
    REFUSED(R.string.error_refused),
    SERVER(R.string.error_server),
    LOCAL_NETWORK_PERMISSION(R.string.error_local_network),
    UNKNOWN(R.string.error_unknown);

    companion object {
        fun from(t: Throwable): NetError = when (t) {
            is UnknownHostException -> UNKNOWN_HOST
            is SocketTimeoutException, is TimeoutCancellationException -> TIMEOUT
            is NoRouteToHostException, is PortUnreachableException -> UNREACHABLE
            is ConnectException -> if (t.message?.contains("ENETUNREACH") == true) UNREACHABLE else REFUSED
            is app.netalizer.core.net.LocalNetworkPermissionException -> LOCAL_NETWORK_PERMISSION
            is SecurityException -> PERMISSION_DENIED
            is HttpStatusException -> SERVER
            is IOException -> if (t.message?.contains("ENETUNREACH") == true) NO_NETWORK else UNKNOWN
            else -> UNKNOWN
        }
    }
}

class HttpStatusException(val code: Int, message: String? = null) : IOException(message ?: "HTTP $code")

/** An error plus optional detail text (raw exception message) for the snackbar. */
data class UiError(val error: NetError, val detail: String? = null) {
    companion object {
        fun from(t: Throwable) = UiError(NetError.from(t), t.message)
    }
}
