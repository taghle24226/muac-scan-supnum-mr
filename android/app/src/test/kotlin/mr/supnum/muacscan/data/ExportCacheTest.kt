package mr.supnum.muacscan.data

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExportCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun startupPurgesOldCopiesAndSharesAreUnique() {
        val old = File(folder.newFolder("exports"), "partial.zip").apply { writeText("partial") }
        val previous = File(folder.newFolder("shares"), "previous.csv").apply { writeText("previous") }
        val cache = ExportCache(folder.root)
        assertFalse(old.exists())
        assertFalse(previous.exists())
        val first = cache.publish("measurements", ".csv") { it.writeText("first") }
        val second = cache.publish("measurements", ".csv") { it.writeText("second") }
        assertNotEquals(first, second)
        assertEquals("first", first.readText())
        assertEquals("second", second.readText())
    }

    @Test fun failedWriteLeavesNoPublishedOrStagedFile() {
        val cache = ExportCache(folder.root)
        val failure = runCatching {
            cache.publish("session", ".zip") { it.writeText("partial"); throw IOException("storage full") }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertTrue(File(folder.root, "exports").listFiles()!!.isEmpty())
        assertTrue(File(folder.root, "shares").listFiles()!!.isEmpty())
    }
}
