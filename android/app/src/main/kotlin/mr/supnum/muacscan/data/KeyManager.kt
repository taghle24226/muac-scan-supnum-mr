package mr.supnum.muacscan.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets of the app (T5.4, T5.6). An AES-256-GCM key that never leaves Android Keystore wraps:
 * - the random SQLCipher passphrase (stored wrapped in private preferences);
 * - the research session files ([encrypt] / [decrypt]).
 * Uninstalling the app or clearing its data makes the stored data unreadable (by design).
 */
class KeyManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("muac_keys", Context.MODE_PRIVATE)

    private fun key(): SecretKey = synchronized(keyLock) {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }

    /** iv (12 bytes) ‖ ciphertext+tag. */
    fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    fun decrypt(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, IV_BYTES))
        return c.doFinal(blob, IV_BYTES, blob.size - IV_BYTES)
    }

    /** Authenticate each session before its enclosing share is published. */
    fun decryptTo(input: InputStream, output: OutputStream) {
        val iv = ByteArray(IV_BYTES)
        DataInputStream(input).readFully(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            cipher.update(buffer, 0, count)?.let(output::write)
        }
        output.write(cipher.doFinal())
    }

    fun databasePassphrase(): ByteArray = synchronized(keyLock) {
        prefs.getString(PREF_DB, null)?.let { return decrypt(Base64.decode(it, Base64.NO_WRAP)) }
        check(!context.getDatabasePath(AppDatabase.NAME).exists()) { "Missing passphrase for existing database" }
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val wrapped = Base64.encodeToString(encrypt(pass), Base64.NO_WRAP)
        if (!prefs.edit().putString(PREF_DB, wrapped).commit()) {
            // commit() updates the in-memory map even when writing to disk fails.
            prefs.edit().remove(PREF_DB).commit()
            throw IOException("Could not persist database passphrase")
        }
        pass
    }

    private companion object {
        val keyLock = Any()
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "muac_scan_data_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val PREF_DB = "db_passphrase_wrapped"
    }
}
