package camferry

import com.kitsch.gx85sync.protocol.CameraHttpException
import org.junit.Assert.*
import org.junit.Test

class ProviderFailureTest {
    @Test fun onlyTransientReadsAreRetriedForKnownFailures() {
        assertTrue(FailureKind.classify(java.net.SocketTimeoutException()).retryable)
        assertFalse(FailureKind.classify(CameraHttpException(404, "gone")).retryable)
        assertFalse(FailureKind.classify(SecurityException()).retryable)
        val expired = ProviderFailure(FailureKind.SESSION_EXPIRED, "expired")
        assertEquals(FailureKind.SESSION_EXPIRED, FailureKind.classify(expired))
        assertFalse(expired.kind.retryable)
    }
}
