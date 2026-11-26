package mr.supnum.muacscan

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/** Sync flavor: TLS to googleapis.com (MediaPipe → Firebase logging) must be refused (§0 rule 2). */
@RunWith(AndroidJUnit4::class)
class TelemetryBlockTest {
    @Test
    fun googleapisIsBlocked() {
        val c = URL("https://firebaselogging-pa.googleapis.com/v1/firelog/legacy/batchlog").openConnection() as HttpsURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            c.responseCode
            fail("connection to googleapis.com was allowed")
        } catch (e: SSLException) {
            // Expected: no trusted certificate authority for googleapis.com.
            android.util.Log.i("MuacScan", "googleapis blocked: $e")
            assertTrue(e.toString().contains("Trust anchor", ignoreCase = true) || e.toString().contains("certif", ignoreCase = true))
        } catch (e: java.io.IOException) {
            // No network on the test device: inconclusive → reported as skipped, not passed.
            assumeTrue("no network: $e", false)
        } finally {
            c.disconnect()
        }
    }
}
