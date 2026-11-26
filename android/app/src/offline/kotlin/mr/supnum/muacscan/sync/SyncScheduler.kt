package mr.supnum.muacscan.sync

import android.content.Context

/** Offline flavor: no synchronisation, no network code (§0 rule 2). */
object SyncScheduler {
    @Suppress("UNUSED_PARAMETER")
    fun apply(context: Context, enabled: Boolean) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun requestNow(context: Context) = Unit
}
