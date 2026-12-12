package camferry

import com.kitsch.gx85sync.protocol.CameraHttpException
import java.io.FileNotFoundException
import java.io.IOException

enum class FailureKind(val retryable: Boolean = false) {
    OFFLINE(true), TIMEOUT(true), UNAUTHORIZED, SESSION_EXPIRED, MISSING, INVALID_RESPONSE, UNKNOWN(true);

    companion object {
        fun classify(error: Exception): FailureKind = when (error) {
            is ProviderFailure -> error.kind
            is java.net.SocketTimeoutException -> TIMEOUT
            is SecurityException -> UNAUTHORIZED
            is FileNotFoundException -> MISSING
            is CameraHttpException -> when (error.statusCode) {
                401, 403 -> UNAUTHORIZED
                404, 410 -> MISSING
                else -> UNKNOWN
            }
            is IOException -> OFFLINE
            else -> UNKNOWN
        }
    }
}

class ProviderFailure(val kind: FailureKind, message: String) : IllegalStateException(message)
