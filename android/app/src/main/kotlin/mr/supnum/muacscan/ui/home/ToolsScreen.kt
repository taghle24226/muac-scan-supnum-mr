package mr.supnum.muacscan.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ui.design.ActionTile
import mr.supnum.muacscan.ui.design.ScreenScaffold

/** Team tools (phase 1 feasibility, stand-alone capture; simulated measurement in debug builds). */
@Composable
fun ToolsScreen(
    onDistance: () -> Unit,
    onObjectTest: () -> Unit,
    onCapture: () -> Unit,
    onCaptureCard: () -> Unit,
    onSimulate: () -> Unit,
    onModels: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenScaffold(
        title = stringResource(R.string.menu_phase1_tools),
        subtitle = stringResource(R.string.tools_sub),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_distance,
    ) {
        if (BuildConfig.DEBUG) {
            ActionTile(R.drawable.pict_rotate, stringResource(R.string.tools_simulate), stringResource(R.string.tools_simulate_sub), emphasized = true, onClick = onSimulate)
        }
        ActionTile(R.drawable.pict_distance, stringResource(R.string.menu_distance), null, onClick = onDistance)
        ActionTile(R.drawable.pict_ok, stringResource(R.string.menu_object_test), null, onClick = onObjectTest)
        ActionTile(R.drawable.pict_tracking, stringResource(R.string.menu_capture), null, onClick = onCapture)
        ActionTile(R.drawable.pict_card, stringResource(R.string.menu_capture_card), null, onClick = onCaptureCard)
        ActionTile(R.drawable.pict_tracking, stringResource(R.string.tools_models), stringResource(R.string.tools_models_sub), onClick = onModels)
    }
}

/** Debug builds: choose which synthetic arm to "measure". */
@Composable
fun SimulationPicker(onPick: (mr.supnum.muacscan.measure.SimulatedCapture.Case) -> Unit, onBack: () -> Unit) {
    ScreenScaffold(
        title = stringResource(R.string.simulate_title),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_rotate,
    ) {
        mr.supnum.muacscan.ui.design.Notice(stringResource(R.string.simulate_explain), mr.supnum.muacscan.ui.theme.Brand.Saffron, R.drawable.pict_rotate)
        ActionTile(R.drawable.pict_arm_uncovered, stringResource(R.string.simulate_case_sam), null) { onPick(mr.supnum.muacscan.measure.SimulatedCapture.Case.SAM) }
        ActionTile(R.drawable.pict_arm_uncovered, stringResource(R.string.simulate_case_mam), null) { onPick(mr.supnum.muacscan.measure.SimulatedCapture.Case.MAM) }
        ActionTile(R.drawable.pict_arm_uncovered, stringResource(R.string.simulate_case_normal), null) { onPick(mr.supnum.muacscan.measure.SimulatedCapture.Case.NORMAL) }
    }
}
