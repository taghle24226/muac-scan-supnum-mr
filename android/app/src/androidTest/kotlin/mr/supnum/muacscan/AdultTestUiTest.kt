package mr.supnum.muacscan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.ui.flow.AdultFormScreen
import mr.supnum.muacscan.ui.flow.AdultResultScreen
import mr.supnum.muacscan.ui.flow.AdultScan
import mr.supnum.muacscan.ui.flow.nextCode
import mr.supnum.muacscan.ui.home.HomeScreen
import mr.supnum.muacscan.ui.theme.MuacScanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Adult test mode: entry from home, consent, result with tape comparison and repeatability. */
@RunWith(AndroidJUnit4::class)
class AdultTestUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun homeOpensAdultTest() {
        var target = ""
        compose.setContent { MuacScanTheme { HomeScreen({ target = "measure" }, {}, {}, onAdultTest = { target = "adult" }) } }
        compose.onNodeWithText("Test sur adulte").performScrollTo().performClick()
        assertEquals("adult", target)
    }

    @Test
    fun adultFormNeedsConsent() {
        var started = false
        compose.setContent {
            MuacScanTheme { AdultFormScreen("V01", {}, "", {}, savedCount = 0, onShare = {}, onCancel = {}, onStart = { started = true }) }
        }
        compose.onNodeWithText("Commencer le scan").assertIsNotEnabled()
        compose.onNodeWithText("✍️ Le volontaire a donné son accord pour la mesure.").performScrollTo().performClick()
        compose.onNodeWithText("Commencer le scan").assertIsEnabled().performClick()
        assertTrue(started)
    }

    private val result = MeasurementResult.Success(
        rawPerimeterMm = 271.2, correctedMuacMm = 271.2, uncertaintyMm = 2.1, model = PerimeterModel.ELLIPSE,
        semiAxisAMm = 46.0, semiAxisBMm = 39.0, orientationRad = 0.2, coverageDeg = 64.0, fitResidualMm = 0.8,
        keyframesUsed = 10, widthsMm = List(10) { 85.0 }, mode = MeasurementMode.ARCORE,
    )

    @Test
    fun adultResultShowsDistanceTapeAndRepeatability() {
        compose.setContent {
            MuacScanTheme {
                Box(Modifier.fillMaxSize().testTag("adult_result")) {
                    AdultResultScreen(
                        result, distanceMm = 612.0, computeMs = 2400, volunteer = "V01",
                        tape = "268", onTape = {},
                        scans = listOf(AdultScan(1, 268.9), AdultScan(2, 271.2)),
                        onAgain = {}, onNext = {}, onFinish = {},
                    )
                }
            }
        }
        compose.onNodeWithText("271 mm").assertIsDisplayed()
        compose.onNodeWithText("Écart application − ruban : +3.2 mm (+1.2 %)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Dans l'objectif de la phase 1 (écart ≤ 10 mm)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Distance caméra–bras : 61 cm").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Écart entre les essais : 2.3 mm (objectif ≤ 5 mm)").performScrollTo().assertIsDisplayed()
        val dir = ApplicationProvider.getApplicationContext<android.content.Context>().getExternalFilesDir(null)!!
        val bmp = compose.onNodeWithTag("adult_result").captureToImage().asAndroidBitmap()
        java.io.File(dir, "adult_result.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun volunteerCodesIncrement() {
        assertEquals("V02", nextCode("V01"))
        assertEquals("V10", nextCode("V09"))
        assertEquals("A100", nextCode("A99"))
        assertEquals("X2", nextCode("X"))
    }
}
