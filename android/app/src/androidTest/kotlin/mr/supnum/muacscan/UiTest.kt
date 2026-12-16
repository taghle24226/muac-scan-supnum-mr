package mr.supnum.muacscan

import org.junit.Assert.assertTrue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import android.view.View
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import mr.supnum.muacscan.core.classification.Classifier
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.data.MeasurementRecord
import mr.supnum.muacscan.core.data.Sex
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import mr.supnum.muacscan.settings.AppSettings
import mr.supnum.muacscan.settings.UiLanguage
import mr.supnum.muacscan.ui.flow.ChildFormScreen
import mr.supnum.muacscan.ui.flow.ChildInfo
import mr.supnum.muacscan.ui.flow.ResultScreen
import mr.supnum.muacscan.ui.home.HomeScreen
import mr.supnum.muacscan.ui.theme.MuacScanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** §9.1 "Interface": mandatory consent, display of the classes, navigation, RTL (instrumented, emulator or phone). */
@RunWith(AndroidJUnit4::class)
class UiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun consentIsMandatory() {
        var result: ChildInfo? = null
        compose.setContent { MuacScanTheme { ChildFormScreen(researchEnabled = false, onCancel = {}, onNext = { result = it }) } }
        compose.onNodeWithText("Âge (mois)").performTextInput("24")
        compose.onNodeWithText("♀ Fille").performClick()
        compose.onNodeWithText("Continuer").assertIsNotEnabled()
        compose.onNodeWithText("L'accord du parent est obligatoire pour continuer.").assertIsDisplayed()
        compose.onNodeWithText("✍️ Le parent ou tuteur a donné son accord pour la mesure.").performScrollTo().performClick()
        compose.onNodeWithText("Continuer").assertIsEnabled().performClick()
        assertEquals(ChildInfo(24, Sex.F, null, false), result)
    }

    @Test
    fun ageOutsideRangeWarns() {
        compose.setContent { MuacScanTheme { ChildFormScreen(false, {}, {}) } }
        compose.onNodeWithText("Âge (mois)").performTextInput("70")
        compose.onNodeWithText("⚠️ Les seuils MUAC de l'OMS ne sont valables que de 6 à 59 mois.").assertIsDisplayed()
    }

    private fun record(muac: Double, oedema: Oedema, uncertainty: Double = 1.0, age: Int = 24): Pair<MeasurementRecord, mr.supnum.muacscan.core.classification.Classification> {
        val cls = Classifier.classify(muac, oedema, uncertainty, MeasurementConfig.DEFAULT, age)
        return MeasurementRecord(
            "id", 0, age, Sex.M, null, muac, muac, uncertainty, cls.nutritionClass, cls.color, cls.needsTapeCheck, oedema,
            MeasurementMode.ARCORE, PerimeterModel.ELLIPSE, 10, 70.0, 0.8, 2000, "test",
        ) to cls
    }

    @Test
    fun severeResultWithTapeCheck() {
        val (r, cls) = record(114.8, Oedema.NO)
        assertEquals(NutritionClass.SAM, cls.nutritionClass)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}) } }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        compose.onNodeWithText(context.getString(R.string.muac_mm_value, 114.8)).assertIsDisplayed()
        compose.onNodeWithText("Malnutrition aiguë sévère (MAS)").assertIsDisplayed()
        compose.onNodeWithText("Référer immédiatement au centre de santé").assertIsDisplayed()
        compose.onNodeWithText("📏 Vérifier au ruban").assertIsDisplayed()
        assertEquals("a real measurement must not say SIMULATION", 0,
            compose.onAllNodesWithTextCount(context.getString(R.string.result_simulated)))
    }

    /** A simulated result says so on the result itself (not only in the history). */
    @Test
    fun simulatedResultIsLabelled() {
        val (r, cls) = record(110.0, Oedema.NO)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}, simulated = true) } }
        compose.onNodeWithText("SIMULATION : bras synthétique, ce n'est pas une mesure réelle.").assertIsDisplayed()
    }

    @Test
    fun normalResultWithoutTapeCheck() {
        val (r, cls) = record(140.0, Oedema.NO)
        assertEquals(ResultColor.GREEN, cls.color)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}) } }
        compose.onNodeWithText("Normal").assertIsDisplayed()
        compose.onNodeWithText("Pas de malnutrition aiguë détectée par le MUAC").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTextCount("📏 Vérifier au ruban"))
    }

    @Test
    fun incompleteAssessmentExplainsTheMissingCheck() {
        val (r, cls) = record(140.0, Oedema.UNKNOWN)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}) } }
        compose.onNodeWithText("Évaluation incomplète").assertIsDisplayed()
        compose.onNodeWithText("Normal").assertDoesNotExist()
    }

    @Test
    fun outOfRangeResultShowsMeasurementWithoutPediatricClass() {
        val (r, cls) = record(140.0, Oedema.NO, age = 60)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}) } }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        compose.onNodeWithText(context.getString(R.string.muac_mm_value, 140.0)).assertIsDisplayed()
        compose.onNodeWithText("Mesure hors tranche d’âge").assertIsDisplayed()
        compose.onNodeWithText("Normal").assertDoesNotExist()
    }

    @Test
    fun oedemaOverridesMuac() {
        val (r, cls) = record(140.0, Oedema.YES)
        compose.setContent { MuacScanTheme { ResultScreen(r, cls, {}, {}) } }
        compose.onNodeWithText("Œdème bilatéral : malnutrition aiguë sévère (MAS)").assertIsDisplayed()
    }

    @Test
    fun tapeEntryIsSaved() {
        val (r, cls) = record(120.0, Oedema.NO)
        var saved by androidx.compose.runtime.mutableStateOf<Double?>(null)
        compose.setContent { MuacScanTheme { ResultScreen(r.copy(tapeMuacMm = saved), cls, { saved = it }, {}) } }
        compose.onNodeWithText("MUAC mesuré au ruban (mm)").performScrollTo().performTextInput("118,5")
        compose.onNodeWithText("Enregistrer la mesure au ruban").performScrollTo().performClick()
        assertEquals(118.5, saved!!, 1e-9)
        compose.onNodeWithText("✓ Mesure au ruban enregistrée").assertIsDisplayed()
    }

    @Test
    fun homeButtonsNavigate() {
        var target: String? = null
        compose.setContent { MuacScanTheme { HomeScreen({ target = "measure" }, { target = "history" }, { target = "settings" }) } }
        compose.onNodeWithText("Hors ligne OK").assertIsDisplayed()
        assertNull(target)
        compose.onNodeWithText("Nouvelle mesure", substring = true).performClick()
        assertEquals("measure", target)
        compose.onNodeWithText("Paramètres", substring = true).performClick()
        assertEquals("settings", target)
    }

    @Test
    fun arabicIsRightToLeft() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = AppSettings(app)
        settings.setUiLanguage(UiLanguage.AR)
        val ctx = AppSettings.wrap(app)
        assertEquals(View.LAYOUT_DIRECTION_RTL, ctx.resources.configuration.layoutDirection)
        assertEquals("قياس جديد", ctx.getString(R.string.home_new_measurement))
        settings.setUiLanguage(UiLanguage.FR)
        assertEquals(View.LAYOUT_DIRECTION_LTR, AppSettings.wrap(app).resources.configuration.layoutDirection)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size

    /** Field diagnostic panel names the failing check with its value and threshold. */
    @Test
    fun diagnosticPanelShowsBlockingCheck() {
        val ui = mr.supnum.muacscan.capture.CaptureUi(
            mode = MeasurementMode.ARCORE,
            failed = setOf(mr.supnum.muacscan.core.quality.QualityCheck.ARM_VISIBLE),
            input = mr.supnum.muacscan.core.quality.LiveFrameInput(true, 120.0, false, null, null, null, 250.0),
            diag = mr.supnum.muacscan.core.capture.FrameDiagnostics(
                personFound = true, shoulderVisibility = 0.42, elbowVisibility = 0.9,
                armIssue = mr.supnum.muacscan.core.capture.ArmIssue.LOW_VISIBILITY,
            ),
        )
        compose.setContent { MuacScanTheme { mr.supnum.muacscan.ui.capture.DiagnosticPanel(ui) } }
        // Compact by default: only the failing check (low visibility) is listed.
        compose.onNodeWithText("épaule 0.42", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Lumière Y = 120", substring = true).assertDoesNotExist()
        // Tap: every check with its value.
        compose.onNodeWithText("Diagnostic", substring = true).performClick()
        compose.onNodeWithText("Lumière Y = 120", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Netteté 250", substring = true).assertIsDisplayed()
    }

    /** Arm placement guide renders (no ARCore needed): empty zone, arm off centre in card mode, arm in place. */
    @Test
    fun armTargetGuideRenders() {
        val zone = mr.supnum.muacscan.core.capture.TargetZone(mr.supnum.muacscan.core.model.Point2(540.0, 1150.0), 420.0, 168.0)
        val cases = listOf(
            "guide_empty" to (null to MeasurementMode.ARCORE),
            "guide_offcenter_card" to (mr.supnum.muacscan.capture.ArmOverlay(
                mr.supnum.muacscan.core.model.Point2(850.0, 600.0), mr.supnum.muacscan.core.model.Point2(860.0, 1000.0),
                mr.supnum.muacscan.core.model.Point2(855.0, 800.0)) to MeasurementMode.CARD),
            "guide_ok" to (mr.supnum.muacscan.capture.ArmOverlay(
                mr.supnum.muacscan.core.model.Point2(545.0, 950.0), mr.supnum.muacscan.core.model.Point2(550.0, 1350.0),
                mr.supnum.muacscan.core.model.Point2(547.0, 1150.0)) to MeasurementMode.ARCORE),
        )
        var case by androidx.compose.runtime.mutableStateOf(cases[0].second)
        compose.setContent {
            MuacScanTheme {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF5A5148))
                        .testTag("guide"),
                ) { mr.supnum.muacscan.ui.capture.ArmTarget(zone, case.first, case.second) }
            }
        }
        val dir = ApplicationProvider.getApplicationContext<android.content.Context>().getExternalFilesDir(null)!!
        cases.forEach { (name, c) ->
            case = c
            compose.waitForIdle()
            val bmp = compose.onNodeWithTag("guide").captureToImage().asAndroidBitmap()
            java.io.File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(bmp.width > 0)
        }
    }
}
