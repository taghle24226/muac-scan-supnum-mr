package mr.supnum.muacscan.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.BigOutlinedButton

/** Team tools (phase 1 feasibility and stand-alone capture), reachable from the settings only. */
@Composable
fun ToolsScreen(onDistance: () -> Unit, onObjectTest: () -> Unit, onCapture: () -> Unit, onCaptureCard: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.menu_phase1_tools), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        BigButton(stringResource(R.string.menu_distance), onDistance)
        BigButton(stringResource(R.string.menu_object_test), onObjectTest)
        BigButton(stringResource(R.string.menu_capture), onCapture)
        BigButton(stringResource(R.string.menu_capture_card), onCaptureCard)
        BigOutlinedButton(stringResource(R.string.back), onBack)
    }
}
