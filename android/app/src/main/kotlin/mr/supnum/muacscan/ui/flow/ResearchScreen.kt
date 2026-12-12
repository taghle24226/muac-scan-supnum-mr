package mr.supnum.muacscan.ui.flow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.data.PinHasher
import mr.supnum.muacscan.ui.common.BigButton
import mr.supnum.muacscan.ui.common.container
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.theme.Brand

/** Research mode (§2.6): PIN creation / unlock, on/off switch, export of all sessions (T5.6). */
@Composable
fun ResearchScreen(onBack: () -> Unit) {
    val store = container().research
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var unlocked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(store.enabled) }
    var hasPin by remember { mutableStateOf(store.hasPin) }
    var count by remember { mutableIntStateOf(store.sessionCount()) }
    LaunchedEffect(Unit) { store.clearExports() }

    @Composable
    fun pinField(value: String, label: Int, onChange: (String) -> Unit) = OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() }.take(12)) }, label = { Text(stringResource(label)) },
        singleLine = true, shape = MaterialTheme.shapes.medium,
        // Keep PIN masking with the existing string-based digit filter.
        visualTransformation = @Suppress("DEPRECATION") PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
    )

    ScreenScaffold(
        title = stringResource(R.string.research_title),
        subtitle = stringResource(R.string.settings_research_sub),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_card,
    ) {
        Notice(stringResource(R.string.research_explain), Brand.Saffron, R.drawable.pict_card)
        when {
            !hasPin -> SectionCard(title = stringResource(R.string.research_set_pin), pict = R.drawable.pict_hold_still) {
                pinField(pin, R.string.research_new_pin) { pin = it }
                pinField(pin2, R.string.research_confirm_pin) { pin2 = it }
                BigButton(stringResource(R.string.research_set_pin), {
                    store.setPin(pin); hasPin = true; unlocked = true
                }, enabled = PinHasher.isValidPin(pin) && pin == pin2)
            }
            !unlocked -> SectionCard(title = stringResource(R.string.research_unlock), pict = R.drawable.pict_hold_still) {
                pinField(pin, R.string.research_pin) { pin = it; error = false }
                BigButton(stringResource(R.string.research_unlock), { if (store.checkPin(pin)) unlocked = true else error = true }, enabled = PinHasher.isValidPin(pin))
                if (error) Text(stringResource(R.string.research_wrong_pin), color = MaterialTheme.colorScheme.error)
            }
            else -> {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Switch(enabled, { on -> if (store.setEnabled(on, pin)) enabled = on })
                        Text(stringResource(if (enabled) R.string.research_on else R.string.research_off), style = MaterialTheme.typography.titleMedium)
                    }
                    Text(stringResource(R.string.research_count, count), style = MaterialTheme.typography.bodyLarge)
                }
                BigButton(stringResource(R.string.research_export_all), {
                    store.export(pin)?.let { shareResearch(context, it) }
                    count = store.sessionCount()
                }, enabled = count > 0)
            }
        }
    }
}
