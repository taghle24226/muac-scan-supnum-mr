package mr.supnum.muacscan

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import mr.supnum.muacscan.measure.SimulatedCapture
import mr.supnum.muacscan.ui.flow.MeasurementFlow
import mr.supnum.muacscan.ui.theme.MuacScanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Navigation audit: the phone's own Back button inside the measurement flow must behave like the on-screen Back
 * buttons and never drop a computed measurement silently (debug build: the camera is replaced by SimulatedCapture).
 */
@RunWith(AndroidJUnit4::class)
class FlowBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var exited = 0

    private fun systemBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun startFlow() {
        compose.setContent {
            MuacScanTheme {
                // Stands for the app's NavHost: a Back that the flow does not handle pops the whole flow (= exit).
                androidx.activity.compose.BackHandler { exited++ }
                MeasurementFlow(onExit = { exited++ }, simulate = SimulatedCapture.Case.NORMAL)
            }
        }
        compose.onNodeWithText("Âge (mois)").performTextInput("24")
        compose.onNodeWithText("♀ Fille").performClick()
        compose.onNodeWithText("✍️ Le parent ou tuteur a donné son accord pour la mesure.").performScrollTo().performClick()
        compose.onNodeWithText("Continuer").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Commencer la mesure")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Back on "Avant la mesure" returns to the child form (like the on-screen Back), it does not leave the flow. */
    @Test
    fun backOnInstructionsReturnsToTheForm() {
        startFlow()
        systemBack()
        compose.waitForIdle()
        assertEquals("the flow was left and the child form lost", 0, exited)
        compose.onNodeWithText("Fiche de l'enfant").assertExists()
    }

    /** Back on the oedema question keeps the computed (unsaved) measurement: the question stays, nothing is lost. */
    @Test
    fun backOnOedemaQuestionDoesNotDropTheMeasurement() {
        val app = compose.activity.applicationContext as MuacScanApp
        val before = runBlocking { app.container.measurements.all().size }
        startFlow()
        compose.onNodeWithText("Commencer la mesure").performClick()
        compose.waitUntil(240_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("gonflement", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        systemBack()
        compose.waitForIdle()
        assertEquals("the flow was left and the measurement lost", 0, exited)
        compose.onNodeWithText("gonflement", substring = true).assertExists()
        compose.onNodeWithText("Non").performClick()
        compose.waitUntil(60_000) { runBlocking { app.container.measurements.all().size } == before + 1 }
        assertFalse(exited > 0)
    }

    /** Onboarding: the phone's Back goes to the previous page, like the on-screen Back (it used to close the app). */
    @Test
    fun backOnOnboardingGoesToThePreviousPage() {
        compose.setContent {
            MuacScanTheme {
                androidx.activity.compose.BackHandler { exited++ }
                mr.supnum.muacscan.ui.home.OnboardingScreen(onDone = {})
            }
        }
        val next = compose.activity.getString(R.string.form_next)
        val intro1 = compose.activity.getString(R.string.intro1_title)
        val intro2 = compose.activity.getString(R.string.intro2_title)
        compose.onNodeWithText(next).performClick()
        compose.onNodeWithText(intro1).assertExists()
        compose.onNodeWithText(next).performClick()
        compose.onNodeWithText(intro2).assertExists()
        systemBack()
        compose.waitForIdle()
        assertEquals("the onboarding was left", 0, exited)
        compose.onNodeWithText(intro1).assertExists()
    }
}
