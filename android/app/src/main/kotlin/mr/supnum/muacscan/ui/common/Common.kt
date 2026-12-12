package mr.supnum.muacscan.ui.common

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import mr.supnum.muacscan.AppContainer
import mr.supnum.muacscan.MuacScanApp
import mr.supnum.muacscan.core.classification.ResultColor
import java.io.File

@Composable
fun container(): AppContainer = (LocalContext.current.applicationContext as MuacScanApp).container

/** Large primary button (≥ 60 dp, bold 20 sp, rounded): the main action of a screen. */
@Composable
fun BigButton(text: String, onClick: () -> Unit, enabled: Boolean = true, color: Color? = null) {
    Button(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        shape = androidx.compose.material3.MaterialTheme.shapes.medium,
        colors = if (color != null) ButtonDefaults.buttonColors(containerColor = color) else ButtonDefaults.buttonColors(),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
    ) { Text(text, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
}

/** Secondary action, same size. */
@Composable
fun BigOutlinedButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        shape = androidx.compose.material3.MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(2.dp, if (enabled) mr.supnum.muacscan.ui.theme.Brand.Green else mr.supnum.muacscan.ui.theme.Brand.Line),
    ) { Text(text, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
}

fun colorOf(c: ResultColor): Color = when (c) {
    ResultColor.RED -> Color(0xFFC62828)
    ResultColor.YELLOW -> Color(0xFFF9A825)
    ResultColor.GREEN -> Color(0xFF2E7D32)
    ResultColor.NEUTRAL -> Color(0xFF455A64)
}

/** Text colour readable on [colorOf] backgrounds. */
fun onColorOf(c: ResultColor): Color = if (c == ResultColor.YELLOW) Color.Black else Color.White

/** Android share sheet (Bluetooth, cable, messaging): works without Internet (§2.4). */
fun shareFile(context: Context, file: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
