package mr.supnum.muacscan.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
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

    @Query("UPDATE measurements SET tapeMuacMm = :tapeMm WHERE id = :id")
    suspend fun setTape(id: String, tapeMm: Double?)

    @Query("SELECT * FROM measurements ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements ORDER BY timestampMs DESC")
    suspend fun all(): List<MeasurementEntity>
}

/** Version 1 = initial schema (exported to app/schemas for future migrations). */
@Database(entities = [MeasurementEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun measurements(): MeasurementDao

    companion object {
        const val NAME = "muac.db"

        /** SQLCipher-encrypted database (§3); the passphrase is protected by Android Keystore. */
        fun open(context: Context, keys: KeyManager): AppDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(keys.databasePassphrase()))
                .build()
        }
    }
}

/** Repository used by the screens. */
class MeasurementRepository(private val dao: MeasurementDao) {
    fun observe(): Flow<List<MeasurementEntity>> = dao.observeAll()
    suspend fun save(r: MeasurementRecord) = dao.insert(MeasurementEntity.from(r))
    suspend fun setTape(id: String, tapeMm: Double?) = dao.setTape(id, tapeMm)
    suspend fun all(): List<MeasurementRecord> = dao.all().map { it.toRecord() }
}
