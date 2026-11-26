package mr.supnum.muacscan.core.data

import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Research-mode PIN (§2.1 E9, T5.6): only a salted PBKDF2-HMAC-SHA256 hash is stored.
 * Format: "pbkdf2$<iterations>$<salt b64>$<hash b64>".
 */
@OptIn(ExperimentalEncodingApi::class)
// kotlin.io.encoding.Base64 (pure Kotlin) instead of java.util.Base64, which needs Android API 26.
object PinHasher {
    const val MIN_LENGTH = 4
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    fun isValidPin(pin: String) = pin.length >= MIN_LENGTH && pin.all { it.isDigit() }

    fun hash(pin: String, random: SecureRandom = SecureRandom()): String {
        require(isValidPin(pin)) { "PIN must be at least $MIN_LENGTH digits" }
        val salt = ByteArray(16).also { random.nextBytes(it) }
        return format(ITERATIONS, salt, derive(pin, salt, ITERATIONS))
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = Base64.decode(parts[2])
        val expected = Base64.decode(parts[3])
        return MessageDigest.isEqual(expected, derive(pin, salt, iterations))
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)).encoded

    private fun format(iterations: Int, salt: ByteArray, hash: ByteArray) =
        "pbkdf2$" + iterations + "$" + Base64.encode(salt) + "$" + Base64.encode(hash)
}
