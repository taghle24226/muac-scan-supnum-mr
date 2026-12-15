package mr.supnum.muacscan.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.data.MeasurementRecord
import mr.supnum.muacscan.core.data.Sex
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Room entity of [MeasurementRecord] (§2.4). Enums stored by name. */
@Entity(tableName = "measurements")
data class MeasurementEntity(
    @PrimaryKey val id: String,
    val timestampMs: Long,
    val ageMonths: Int,
    val sex: String,
    val householdCode: String?,
    val rawMuacMm: Double,
    val correctedMuacMm: Double,
    val uncertaintyMm: Double,
    val nutritionClass: String,
    val color: String,
    val needsTapeCheck: Boolean,
    val oedema: String,
    val mode: String,
    val model: String,
    val keyframesUsed: Int,
    val coverageDeg: Double,
    val fitResidualMm: Double,
    val computeMs: Long,
    val appVersion: String,
    val tapeMuacMm: Double?,
    val researchSessionId: String?,
    /** Time of successful synchronisation (sync flavor, phase 7); null = not sent. Added in schema v2. */
    @ColumnInfo(defaultValue = "NULL") val syncedAtMs: Long? = null,
    @ColumnInfo(defaultValue = "0") val revision: Long = 0,
) {
    fun toRecord() = MeasurementRecord(
        id, timestampMs, ageMonths, Sex.valueOf(sex), householdCode, rawMuacMm, correctedMuacMm, uncertaintyMm,
        NutritionClass.valueOf(nutritionClass), ResultColor.valueOf(color), needsTapeCheck, Oedema.valueOf(oedema),
        MeasurementMode.valueOf(mode), PerimeterModel.valueOf(model), keyframesUsed, coverageDeg, fitResidualMm,
        computeMs, appVersion, tapeMuacMm, researchSessionId,
    )

    companion object {
        fun from(r: MeasurementRecord) = MeasurementEntity(
            r.id, r.timestampMs, r.ageMonths, r.sex.name, r.householdCode, r.rawMuacMm, r.correctedMuacMm, r.uncertaintyMm,
            r.nutritionClass.name, r.color.name, r.needsTapeCheck, r.oedema.name, r.mode.name, r.model.name,
            r.keyframesUsed, r.coverageDeg, r.fitResidualMm, r.computeMs, r.appVersion, r.tapeMuacMm, r.researchSessionId,
        )
    }
}

@Dao
interface MeasurementDao {
    @Insert
    suspend fun insert(e: MeasurementEntity)

    @Query("UPDATE measurements SET tapeMuacMm = :tapeMm, revision = revision + 1, syncedAtMs = NULL WHERE id = :id")
    suspend fun setTape(id: String, tapeMm: Double?): Int

    @Query("SELECT * FROM measurements ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements ORDER BY timestampMs DESC")
    suspend fun all(): List<MeasurementEntity>

    /** Oldest first, so an interrupted sync resumes in order. */
    @Query("SELECT * FROM measurements WHERE syncedAtMs IS NULL ORDER BY timestampMs ASC LIMIT :limit")
    suspend fun unsynced(limit: Int): List<MeasurementEntity>

    @Query("UPDATE measurements SET syncedAtMs = :at WHERE id = :id AND revision = :revision")
    suspend fun markSynced(id: String, revision: Long, at: Long)
}

/**
 * v1 = initial schema; v2 = `syncedAtMs` (phase 7). Schemas are exported to app/schemas and the
 * migration is tested in MigrationTest (instrumented).
 */
@Database(entities = [MeasurementEntity::class], version = 3, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun measurements(): MeasurementDao

    companion object {
        const val NAME = "muac.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE measurements ADD COLUMN syncedAtMs INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE measurements ADD COLUMN revision INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** SQLCipher-encrypted database (§3); the passphrase is protected by Android Keystore. */
        fun open(context: Context, keys: KeyManager): AppDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(keys.databasePassphrase()))
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}

/** Repository used by the screens. */
class MeasurementRepository(private val dao: MeasurementDao) {
    fun observe(): Flow<List<MeasurementEntity>> = dao.observeAll()
    suspend fun save(r: MeasurementRecord) = dao.insert(MeasurementEntity.from(r))
    suspend fun setTape(id: String, tapeMm: Double?) {
        check(dao.setTape(id, tapeMm) == 1) { "Measurement no longer exists" }
    }
    suspend fun unsynced(limit: Int): List<MeasurementEntity> = dao.unsynced(limit)
    suspend fun markSynced(row: MeasurementEntity, at: Long) = dao.markSynced(row.id, row.revision, at)
    suspend fun all(): List<MeasurementRecord> = dao.all().map { it.toRecord() }
}
