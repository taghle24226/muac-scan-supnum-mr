package mr.supnum.muacscan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import mr.supnum.muacscan.measure.SimulatedCapture
import mr.supnum.muacscan.settings.AppSettings
import mr.supnum.muacscan.ui.home.SimulationPicker
import mr.supnum.muacscan.ui.capture.CaptureScreen
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.ui.flow.AdultTestFlow
import mr.supnum.muacscan.ui.flow.HistoryScreen
import mr.supnum.muacscan.ui.flow.MeasurementFlow
import mr.supnum.muacscan.ui.flow.ResearchScreen
import mr.supnum.muacscan.ui.home.AboutScreen
import mr.supnum.muacscan.ui.home.HomeScreen
import mr.supnum.muacscan.ui.home.OnboardingScreen
import mr.supnum.muacscan.ui.home.SettingsScreen
import mr.supnum.muacscan.ui.home.ToolsScreen
import mr.supnum.muacscan.ui.phase1.DistanceScreen
import mr.supnum.muacscan.ui.phase1.ObjectTestScreen
import mr.supnum.muacscan.ui.theme.MuacScanTheme

class MainActivity : ComponentActivity() {
    /** Applies the interface language chosen in the app (French / Arabic RTL), §2.7. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppSettings.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MuacScanTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { MuacScanNav() }
            }
        }
    }
}

/** Routes of the app (§2.1 screens E0–E9). */
object Routes {
    const val ONBOARDING = "e0"
    const val HOME = "e1"
    const val MEASURE = "measure"
    const val ADULT_TEST = "adult_test"
    const val HISTORY = "e8"
    const val SETTINGS = "e9"
    const val RESEARCH = "research"
    const val ABOUT = "about"
    const val TOOLS = "tools"
    const val DISTANCE = "tools/distance"
    const val OBJECT_TEST = "tools/object"
    const val CAPTURE = "tools/capture"
    const val CAPTURE_CARD = "tools/capture_card"
    const val SIMULATE = "tools/simulate"
    val CAMERA = setOf(MEASURE, ADULT_TEST, DISTANCE, OBJECT_TEST, CAPTURE, CAPTURE_CARD)
}

@Composable
fun MuacScanNav(nav: NavHostController = rememberNavController()) {
    val c = container()
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val deniedText = stringResource(R.string.camera_permission_denied)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending?.let { if (granted) nav.navigate(it) else Toast.makeText(context, deniedText, Toast.LENGTH_LONG).show() }
        pending = null
    }
    fun go(route: String) {
        if (route in Routes.CAMERA && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pending = route
            permission.launch(Manifest.permission.CAMERA)
        } else {
            nav.navigate(route)
        }
    }
    val back: () -> Unit = { nav.popBackStack() }
    val settings by c.settings.state.collectAsState()
    // Decided once: changing settings later must not reset the navigation graph.
    val start = rememberSaveable { if (settings.onboardingDone) Routes.HOME else Routes.ONBOARDING }
    NavHost(nav, startDestination = start) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = { nav.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } } })
        }
        composable(Routes.HOME) {
            HomeScreen(onMeasure = { go(Routes.MEASURE) }, onHistory = { go(Routes.HISTORY) }, onSettings = { go(Routes.SETTINGS) }, onAdultTest = { go(Routes.ADULT_TEST) })
        }
        composable(Routes.MEASURE) { MeasurementFlow(onExit = back, forceCardMode = c.settings.forceCard()) }
        composable(Routes.ADULT_TEST) { AdultTestFlow(onExit = back, forceCardMode = c.settings.forceCard()) }
        composable(Routes.HISTORY) { HistoryScreen(onBack = back) }
        composable(Routes.SETTINGS) {
            SettingsScreen(onResearch = { go(Routes.RESEARCH) }, onAbout = { go(Routes.ABOUT) }, onTools = { go(Routes.TOOLS) }, onBack = back)
        }
        composable(Routes.RESEARCH) { ResearchScreen(onBack = back) }
        composable(Routes.ABOUT) { AboutScreen(onBack = back) }
        composable(Routes.TOOLS) {
            ToolsScreen(
                onDistance = { go(Routes.DISTANCE) }, onObjectTest = { go(Routes.OBJECT_TEST) },
                onCapture = { go(Routes.CAPTURE) }, onCaptureCard = { go(Routes.CAPTURE_CARD) },
                onSimulate = { go(Routes.SIMULATE) }, onBack = back,
            )
        }
        composable(Routes.DISTANCE) { DistanceScreen(onBack = back) }
        composable(Routes.OBJECT_TEST) { ObjectTestScreen(onBack = back) }
        composable(Routes.CAPTURE) { CaptureScreen(onBack = back) }
        composable(Routes.CAPTURE_CARD) { CaptureScreen(onBack = back, forceCardMode = true) }
        if (BuildConfig.DEBUG) {
            composable(Routes.SIMULATE) {
                SimulationPicker(onPick = { case -> nav.navigate("${Routes.SIMULATE}/${case.name}") }, onBack = back)
            }
            composable("${Routes.SIMULATE}/{case}") { entry ->
                val case = SimulatedCapture.Case.valueOf(entry.arguments?.getString("case") ?: "NORMAL")
                MeasurementFlow(onExit = { nav.popBackStack(Routes.TOOLS, inclusive = false) }, simulate = case)
            }
        }
    }
}
