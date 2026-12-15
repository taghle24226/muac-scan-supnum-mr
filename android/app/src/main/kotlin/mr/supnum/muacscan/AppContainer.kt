package mr.supnum.muacscan

import android.content.Context
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.data.AppDatabase
import mr.supnum.muacscan.data.ExportCache
import mr.supnum.muacscan.data.KeyManager
import mr.supnum.muacscan.data.MeasurementRepository
import mr.supnum.muacscan.measure.MeasurementOrchestrator
import mr.supnum.muacscan.research.ResearchStore
import mr.supnum.muacscan.settings.AppSettings
import mr.supnum.muacscan.vision.ArmSegmenter
import mr.supnum.muacscan.vision.VisionModels

/** Manual dependency injection (§4.2). One instance, created by [MuacScanApp]. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val config: MeasurementConfig = MeasurementConfig.DEFAULT
    val keys = KeyManager(app)
    val database: AppDatabase by lazy { AppDatabase.open(app, keys) }
    val measurements: MeasurementRepository by lazy { MeasurementRepository(database.measurements()) }
    val exports = ExportCache(app.cacheDir)
    val research = ResearchStore(app, keys, exports)
    val settings = AppSettings(app)

    /** MobileSAM sessions are heavy (≈ 25 MB of weights): created once, on first use, off the main thread. */
    private var segmenter: ArmSegmenter? = null

    @Synchronized
    fun segmenter(): ArmSegmenter =
        segmenter ?: VisionModels.armSegmenter(app, VisionModels.reference.armSegmentation, config).also { segmenter = it }

    val orchestrator: MeasurementOrchestrator by lazy { MeasurementOrchestrator(::segmenter, config) }
}
