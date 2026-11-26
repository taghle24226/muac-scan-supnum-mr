package mr.supnum.muacscan.sync

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** T7.1: real TLS round trips against a local HTTPS server with a self-signed certificate. */
class HttpsUploaderTest {
    private lateinit var server: HttpsServer
    private lateinit var client: SSLContext
    private var nextStatus = 200
    private var lastBody = ""
    private var lastAuth: String? = null
    private var lastType: String? = null

    @Before
    fun start() {
        val pass = "changeit".toCharArray()
        val ks = File.createTempFile("muac-test", ".p12").apply { delete() }
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val p = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "srv", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
            "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
            "-keystore", ks.path, "-storetype", "PKCS12", "-storepass", String(pass), "-keypass", String(pass),
        ).redirectErrorStream(true).start()
        check(p.waitFor() == 0) { p.inputStream.bufferedReader().readText() }
        val store = KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, pass) } }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, pass) }
        val serverCtx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        client = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
        server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(serverCtx)
        server.createContext("/api/muac") { ex ->
            lastBody = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            lastAuth = ex.requestHeaders.getFirst("Authorization")
            lastType = ex.requestHeaders.getFirst("Content-Type")
            val resp = "{}".toByteArray()
            ex.sendResponseHeaders(nextStatus, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
        server.start()
        ks.delete()
    }

    @After
    fun stop() = server.stop(0)

    private val url get() = "https://localhost:${server.address.port}/api/muac"
    private fun uploader(trusted: Boolean = true) = HttpsUploader(5000, 5000, if (trusted) client.socketFactory else null)

    @Test
    fun okSendsBodyAndToken() {
        assertEquals(HttpsUploader.Outcome.Ok, uploader().post(url, """{"a":"é"}""", "secret"))
        assertEquals("""{"a":"é"}""", lastBody)
        assertEquals("Bearer secret", lastAuth)
        assertTrue(lastType!!.startsWith("application/json"))
    }

    @Test
    fun serverErrorsAreRetried() {
        nextStatus = 503
        assertTrue(uploader().post(url, "{}", null) is HttpsUploader.Outcome.Retry)
        nextStatus = 429
        assertTrue(uploader().post(url, "{}", null) is HttpsUploader.Outcome.Retry)
    }

    @Test
    fun clientErrorsAreRejected() {
        nextStatus = 401
        assertEquals(HttpsUploader.Outcome.Rejected("HTTP 401"), uploader().post(url, "{}", null))
    }

    @Test
    fun untrustedCertificateIsNotAccepted() {
        // Default trust store: the self-signed certificate must be refused (retry later, nothing sent).
        lastBody = ""
        assertTrue(uploader(trusted = false).post(url, "{}", null) is HttpsUploader.Outcome.Retry)
        assertEquals("", lastBody)
    }

    @Test
    fun plainHttpAndBadUrlsAreRefused() {
        assertEquals(HttpsUploader.Outcome.Rejected("https only"), uploader().post("http://localhost/x", "{}", null))
        assertEquals(HttpsUploader.Outcome.Rejected("bad url"), uploader().post("not a url", "{}", null))
    }

    @Test
    fun unreachableServerIsRetried() {
        assertTrue(uploader().post("https://127.0.0.1:1/x", "{}", null) is HttpsUploader.Outcome.Retry)
    }
}
