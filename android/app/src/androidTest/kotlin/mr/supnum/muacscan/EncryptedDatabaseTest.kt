package mr.supnum.muacscan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mr.supnum.muacscan.data.AppDatabase
import mr.supnum.muacscan.data.KeyManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * The measurement database on the phone is encrypted (SQLCipher, key protected by Android Keystore): the file must not
 * start with the plain SQLite header and a value written through Room must not appear in clear in the files.
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {
    @Test
    fun databaseFileIsEncrypted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val canary = "CANARY-" + UUID.randomUUID().toString().take(8)
        val db = AppDatabase.open(context, KeyManager(context))
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO measurements (id, timestampMs, ageMonths, sex, householdCode, rawMuacMm, correctedMuacMm, uncertaintyMm, " +
                "nutritionClass, color, needsTapeCheck, oedema, mode, model, keyframesUsed, coverageDeg, fitResidualMm, computeMs, " +
                "appVersion, tapeMuacMm, researchSessionId) VALUES ('$canary', 1, 24, 'F', '$canary', 120.0, 121.0, 2.0, 'MAM', " +
                "'YELLOW', 1, 'NO', 'ARCORE', 'ELLIPSE', 10, 70.0, 0.8, 2000, 'test', NULL, NULL)",
        )
        db.openHelper.writableDatabase.execSQL("DELETE FROM measurements WHERE id = '$canary'")
        db.close()
        val main = context.getDatabasePath(AppDatabase.NAME)
        assertTrue("database file exists", main.exists())
        val header = main.inputStream().use { s -> ByteArray(16).also { s.read(it) } }
        assertFalse("plain SQLite header: database not encrypted", String(header, Charsets.ISO_8859_1).startsWith("SQLite format 3"))
        for (f in listOf(main, File(main.path + "-wal"), File(main.path + "-journal")).filter { it.exists() }) {
            val bytes = String(f.readBytes(), Charsets.ISO_8859_1)
            assertFalse("value found in clear in ${f.name}", bytes.contains(canary))
        }
    }
}
