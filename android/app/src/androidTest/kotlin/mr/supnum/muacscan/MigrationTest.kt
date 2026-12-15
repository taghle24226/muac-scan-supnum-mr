package mr.supnum.muacscan

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mr.supnum.muacscan.data.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T5.4 / T7.1: schema v1 → v2 keeps existing measurements and adds an empty sync flag. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migrate1Through3() {
        helper.createDatabase(DB, 1).apply {
            execSQL(
                "INSERT INTO measurements (id, timestampMs, ageMonths, sex, householdCode, rawMuacMm, correctedMuacMm, uncertaintyMm, " +
                    "nutritionClass, color, needsTapeCheck, oedema, mode, model, keyframesUsed, coverageDeg, fitResidualMm, computeMs, " +
                    "appVersion, tapeMuacMm, researchSessionId) VALUES ('a', 1, 24, 'F', NULL, 120.0, 121.0, 2.0, 'MAM', 'YELLOW', 1, " +
                    "'NO', 'ARCORE', 'ELLIPSE', 10, 70.0, 0.8, 2000, '0.1.0', NULL, NULL)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB, 3, true, AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
        db.query("SELECT id, correctedMuacMm, syncedAtMs, revision FROM measurements").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("a", c.getString(0))
            assertEquals(121.0, c.getDouble(1), 1e-9)
            assertTrue(c.isNull(2))
            assertEquals(0L, c.getLong(3))
        }
    }

    private companion object {
        const val DB = "migration-test.db"
    }
}
