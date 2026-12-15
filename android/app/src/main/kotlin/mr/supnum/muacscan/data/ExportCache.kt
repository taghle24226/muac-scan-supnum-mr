package mr.supnum.muacscan.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Only completed shares are exposed through FileProvider. Writers run on Dispatchers.IO. */
class ExportCache(cacheDir: File) {
    private val staging = File(cacheDir, "exports")
    private val shared = File(cacheDir, "shares")
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // The previous process may have died before expiry or in the middle of a write.
        purge(staging)
        purge(shared)
    }

    private fun purge(dir: File) {
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun clearStaging() {
        cleanup.launch { synchronized(this@ExportCache) { purge(staging) } }
    }

    @Synchronized
    fun publish(prefix: String, suffix: String, write: (File) -> Unit): File {
        for (dir in listOf(staging, shared)) {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create export directory")
        }
        val tmp = File.createTempFile("${prefix}_${System.currentTimeMillis()}_", suffix, staging)
        try {
            write(tmp)
            val out = File(shared, tmp.name)
            if (out.exists() || !tmp.renameTo(out)) throw IOException("Cannot publish export")
            cleanup.launch { delay(SHARE_LIFETIME_MS); out.delete() }
            return out
        } finally {
            tmp.delete()
        }
    }

    private companion object {
        const val SHARE_LIFETIME_MS = 15 * 60_000L
    }
}
