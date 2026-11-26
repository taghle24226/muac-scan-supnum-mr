package mr.supnum.muacscan

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import mr.supnum.muacscan.ui.capture.CaptureScreen
import mr.supnum.muacscan.ui.flow.HistoryScreen
import mr.supnum.muacscan.ui.flow.MeasurementFlow
import mr.supnum.muacscan.ui.flow.ResearchScreen
import mr.supnum.muacscan.ui.phase1.DistanceScreen
import mr.supnum.muacscan.ui.phase1.ObjectTestScreen
import mr.supnum.muacscan.ui.theme.MuacScanTheme

/**
 * Phase 1 shell: feasibility tools (T1.2 distance, T1.3 object test).
 * The full navigation E0–E9 replaces this menu in phase 6.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MuacScanTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Phase1App()
                }
            }
        }
    }
}

private enum class Screen { MENU, MEASURE, MEASURE_CARD, HISTORY, RESEARCH, DISTANCE, OBJECT_TEST, CAPTURE, CAPTURE_CARD }

@Composable
private fun Phase1App() {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MENU) }
    var pending by rememberSaveable { mutableStateOf<Screen?>(null) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let { screen = it } else denied = true
        pending = null
    }
    fun open(target: Screen) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            screen = target
        } else {
            pending = target
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    BackHandler(enabled = screen != Screen.MENU) { screen = Screen.MENU }
    when (screen) {
        Screen.MENU -> Menu(denied, ::open) { screen = it }
        Screen.DISTANCE -> DistanceScreen(onBack = { screen = Screen.MENU })
        Screen.OBJECT_TEST -> ObjectTestScreen(onBack = { screen = Screen.MENU })
        Screen.MEASURE -> MeasurementFlow(onExit = { screen = Screen.MENU })
        Screen.MEASURE_CARD -> MeasurementFlow(onExit = { screen = Screen.MENU }, forceCardMode = true)
        Screen.HISTORY -> HistoryScreen(onBack = { screen = Screen.MENU })
        Screen.RESEARCH -> ResearchScreen(onBack = { screen = Screen.MENU })
        Screen.CAPTURE -> CaptureScreen(onBack = { screen = Screen.MENU })
        Screen.CAPTURE_CARD -> CaptureScreen(onBack = { screen = Screen.MENU }, forceCardMode = true)
    }
}

@Composable
private fun Menu(cameraDenied: Boolean, open: (Screen) -> Unit, go: (Screen) -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.phase1_title), fontSize = 20.sp)
        Text(stringResource(R.string.offline_ok), fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
        Button(onClick = { open(Screen.MEASURE) }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
            Text(stringResource(R.string.menu_new_measurement), fontSize = 22.sp)
        }
        Button(onClick = { open(Screen.MEASURE_CARD) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_new_measurement_card), fontSize = 20.sp)
        }
        Button(onClick = { go(Screen.HISTORY) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_history), fontSize = 20.sp)
        }
        Button(onClick = { go(Screen.RESEARCH) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_research), fontSize = 20.sp)
        }
        Text(stringResource(R.string.menu_phase1_tools), fontSize = 18.sp)
        Button(onClick = { open(Screen.CAPTURE) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_capture), fontSize = 20.sp)
        }
        Button(onClick = { open(Screen.CAPTURE_CARD) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_capture_card), fontSize = 20.sp)
        }
        Button(onClick = { open(Screen.DISTANCE) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_distance), fontSize = 20.sp)
        }
        Button(onClick = { open(Screen.OBJECT_TEST) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(R.string.menu_object_test), fontSize = 20.sp)
        }
        if (cameraDenied) Text(stringResource(R.string.camera_permission_denied), fontSize = 18.sp, color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.disclaimer), fontSize = 18.sp)
    }
}
