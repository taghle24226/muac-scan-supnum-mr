package mr.supnum.muacscan.sync

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * POSTs one JSON batch over HTTPS (T7.1). java.net only (no extra library), testable on the JVM.
 * Plain HTTP and redirects are refused; certificates are checked by the platform.
 */
class HttpsUploader(
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
    /** Tests only: trust a self-signed server. */
    private val socketFactory: SSLSocketFactory? = null,
) {
    sealed interface Outcome {
        data object Ok : Outcome
        /** Network problem or server error (5xx, 408, 429): try again later. */
        data class Retry(val reason: String) : Outcome
        /** Permanent refusal (other 4xx, bad URL): do not retry automatically. */
        data class Rejected(val reason: String) : Outcome
    }

    fun post(url: String, json: String, token: String?): Outcome {
        val u = try {
            URL(url)
        } catch (e: Exception) {
            return Outcome.Rejected("bad url")
        }
        if (u.protocol != "https" || u.host.isNullOrBlank()) return Outcome.Rejected("https only")
        return try {
            val c = u.openConnection() as HttpsURLConnection
            socketFactory?.let { c.sslSocketFactory = it }
            c.instanceFollowRedirects = false
            c.connectTimeout = connectTimeoutMs
            c.readTimeout = readTimeoutMs
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) c.setRequestProperty("Authorization", "Bearer $token")
            val bytes = json.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            runCatching { (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } }
            c.disconnect()
            when {
                code in 200..299 -> Outcome.Ok
                code >= 500 || code == 408 || code == 429 -> Outcome.Retry("HTTP $code")
                else -> Outcome.Rejected("HTTP $code")
            }
        } catch (e: IOException) {
            Outcome.Retry(e.javaClass.simpleName)
        }
    }
}
