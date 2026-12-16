package mr.supnum.muacscan

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import mr.supnum.muacscan.capture.CameraState
import mr.supnum.muacscan.capture.StandaloneCameraInfo
import mr.supnum.muacscan.capture.StandaloneUi
import mr.supnum.muacscan.core.capture.CalibrationStatus
import mr.supnum.muacscan.core.capture.StandaloneCheck
import mr.supnum.muacscan.core.capture.StandaloneFailure
import mr.supnum.muacscan.core.capture.StandaloneInstruction
import mr.supnum.muacscan.core.capture.StandaloneLive
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.settings.AppSettings
import mr.supnum.muacscan.settings.UiLanguage
import mr.supnum.muacscan.ui.capture.StandaloneCaptureScreen
import mr.supnum.muacscan.ui.capture.StandaloneOverlay
import mr.supnum.muacscan.ui.common.calibrationReasonText
import mr.supnum.muacscan.ui.common.detectModes
import mr.supnum.muacscan.ui.home.SettingsScreen
import mr.supnum.muacscan.ui.theme.MuacScanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * EXPERIMENTAL standalone ArUco screen (emulator): the overlay shows only values present in the state ("—" or
 * "calculé après 2 vues" otherwise), refusals and interruption are explained, French and Arabic (RTL). The camera
 * capture itself needs a physical phone (factory calibration): not tested here.
 */
@RunWith(AndroidJUnit4::class)
class StandaloneUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val target = MeasurementConfig.DEFAULT.standalone

    private fun live(block: StandaloneLive.() -> StandaloneLive = { this }) =
        StandaloneLive(targetViews = target.targetViews, targetCoverageDeg = target.targetCoverageDeg).block()

    @Test
    fun missingMarkerShowsNoInventedValues() {
        val ui = StandaloneUi(live = live { copy(instruction = StandaloneInstruction.SHOW_CARD, failed = setOf(StandaloneCheck.MARKER)) },
            camera = CameraState.Running, imageWidth = 1440, imageHeight = 1080)
        compose.setContent { MuacScanTheme { StandaloneOverlay(ui, {}, {}) } }
        compose.onNodeWithText("Montrez la carte ArUco en entier").assertIsDisplayed()
        compose.onNodeWithTag("sa_views").assertIsDisplayed()
        compose.onNodeWithText("Vues valides : 0 / 10").assertIsDisplayed()
        compose.onNodeWithText("Tour du bras : calculé après 2 vues").assertIsDisplayed()
        compose.onNodeWithText("Carte : absente", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Distance téléphone–carte", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Bras et carte immobiles", substring = true).assertDoesNotExist()
    }

    @Test
    fun progressComesFromTheState() {
        val ui = StandaloneUi(live = live {
            copy(instruction = StandaloneInstruction.TURN_AROUND, markerFound = true, armFound = true, validViews = 4, coverageDeg = 22.4,
                cameraToCardMm = 412.0, reprojectionPx = 0.31, motionMm = 2.5, brightness = 130.0, blurVariance = 280.0, sleeveFraction = 0.02)
        }, camera = CameraState.Running)
        compose.setContent { MuacScanTheme { StandaloneOverlay(ui, {}, {}) } }
        compose.onNodeWithText("Tournez lentement autour du bras, carte toujours visible").assertIsDisplayed()
        compose.onNodeWithText("Vues valides : 4 / 10").assertIsDisplayed()
        compose.onNodeWithText("Tour du bras : 22° / 40°").assertIsDisplayed()
        compose.onNodeWithText("Distance téléphone–carte : 41 cm", substring = true).assertIsDisplayed()
        compose.onNodeWithText("écart 0.31 px", substring = true).assertIsDisplayed()
        compose.onNodeWithText("écart 2.5 mm", substring = true).assertIsDisplayed()
    }

    @Test
    fun clothedArmAndMotionAreExplained() {
        val ui = StandaloneUi(live = live {
            copy(instruction = StandaloneInstruction.UNCOVER_ARM, markerFound = true, armFound = true, sleeveFraction = 0.6,
                brightness = 120.0, blurVariance = 250.0, failed = setOf(StandaloneCheck.SLEEVE))
        }, camera = CameraState.Running)
        compose.setContent { MuacScanTheme { StandaloneOverlay(ui, {}, {}) } }
        compose.onNodeWithText("Découvrez le bras (relevez la manche)").assertIsDisplayed()
        compose.onNodeWithText("✗ Manche : 60 % du bras couvert (max 20 %)").assertIsDisplayed()
    }

    @Test
    fun interruptionAndCancelAreHandled() {
        var restarted = 0
        var back = 0
        val ui = StandaloneUi(live = live { copy(instruction = StandaloneInstruction.FAILED, failure = StandaloneFailure.INTERRUPTED) },
            camera = CameraState.Disconnected)
        compose.setContent { MuacScanTheme { StandaloneOverlay(ui, { restarted++ }, { back++ }) } }
        compose.onNodeWithText("La caméra a été interrompue. Les vues ont été effacées : recommencez.").assertIsDisplayed()
        compose.onNodeWithText("Recommencer").performClick()
        assertEquals(1, restarted)
        compose.onNodeWithText("Retour").performClick()
        assertEquals(1, back)
    }

    @Test
    fun everyFailureHasItsMessage() {
        for (f in StandaloneFailure.entries) {
            val text = ApplicationProvider.getApplicationContext<android.content.Context>().getString(mr.supnum.muacscan.ui.capture.failureText(f))
            assertTrue(f.name, text.isNotBlank())
        }
    }

    @Test
    fun arabicOverlayIsRightToLeft() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = AppSettings(app)
        settings.setUiLanguage(UiLanguage.AR)
        try {
            val ctx = AppSettings.wrap(app)
            val ui = StandaloneUi(live = live { copy(instruction = StandaloneInstruction.SHOW_CARD) }, camera = CameraState.Running)
            compose.setContent {
                CompositionLocalProvider(LocalContext provides ctx, LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MuacScanTheme { StandaloneOverlay(ui, {}, {}) }
                }
            }
            compose.onNodeWithText("أظهر بطاقة ArUco كاملة").assertIsDisplayed()
            compose.onNodeWithText("الزوايا الصالحة: 0 / 10").assertIsDisplayed()
            compose.onNodeWithText("الدوران حول الذراع: يُحسب بعد زاويتين").assertIsDisplayed()
            assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, ctx.resources.configuration.layoutDirection)
        } finally {
            settings.setUiLanguage(UiLanguage.FR)
        }
    }

    /** On a phone without factory calibration (this emulator), the screen explains why and never opens another mode. */
    @Test
    fun unavailableModeExplainsWhy() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = StandaloneCameraInfo.probe(app, MeasurementConfig.DEFAULT.standalone)
        org.junit.Assume.assumeTrue("this device publishes a calibration: covered by the physical-phone protocol", info.status != CalibrationStatus.AVAILABLE)
        compose.setContent { MuacScanTheme { StandaloneCaptureScreen(onBack = {}) } }
        compose.onNodeWithText("Ce mode ne peut pas être utilisé sur ce téléphone").assertIsDisplayed()
        compose.onNodeWithText(app.getString(calibrationReasonText(info.status))).assertIsDisplayed()
    }

    /** Settings list the three modes with the reason of each unavailability; the experimental one only when usable. */
    @Test
    fun settingsListTheModesWithReasons() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val modes = detectModes(app, AppSettings(app).state.value.depthSupported)
        assertEquals(listOf(MeasurementMode.ARCORE, MeasurementMode.CARD, MeasurementMode.STANDALONE_ARUCO), modes.map { it.mode })
        compose.setContent { MuacScanTheme { SettingsScreen({}, {}, {}, {}) } }
        for (o in modes) compose.onNodeWithTag("mode_" + o.mode.name).performScrollTo().assertIsDisplayed()
        val standalone = modes.first { it.mode == MeasurementMode.STANDALONE_ARUCO }
        if (!standalone.available) compose.onNodeWithText("ArUco autonome (expérimental)").assertDoesNotExist()
    }
}
