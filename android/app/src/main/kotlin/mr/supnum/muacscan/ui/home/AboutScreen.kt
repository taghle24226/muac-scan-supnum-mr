package mr.supnum.muacscan.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.ui.design.Notice
import mr.supnum.muacscan.ui.design.ScreenScaffold
import mr.supnum.muacscan.ui.design.SectionCard
import mr.supnum.muacscan.ui.theme.Brand

/** Third-party software shipped in the APK (§7; full list in docs/THIRD_PARTY_LICENSES.md). */
private val THIRD_PARTY = listOf(
    "ARCore (Google)" to "Google APIs Terms of Service",
    "MediaPipe Tasks Vision + models (Google)" to "Apache 2.0",
    "MobileSAM (C. Zhang et al.)" to "Apache 2.0",
    "ONNX Runtime (Microsoft)" to "MIT",
    "SQLCipher for Android (Zetetic)" to "BSD 3-Clause",
    "AndroidX: Compose, Room, Navigation, Lifecycle, Core" to "Apache 2.0",
    "Kotlin, kotlinx.coroutines (JetBrains)" to "Apache 2.0",
    "ArUco DICT_4X4_50 dictionary (OpenCV)" to "Apache 2.0",
    "Guava, Protobuf, AutoValue… (transitive)" to "Apache 2.0 / BSD",
    "Checker Framework qualifiers (transitive)" to "MIT",
)

/** Notice required by the BSD licence of SQLCipher (binary redistribution). */
private const val SQLCIPHER_NOTICE = """SQLCipher for Android — Copyright (c) 2008-2023, ZETETIC LLC. All rights reserved.
Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met: (1) redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer; (2) redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution; (3) neither the name of the ZETETIC LLC nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.
THIS SOFTWARE IS PROVIDED BY ZETETIC LLC "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL ZETETIC LLC BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE."""

/** SupNum project team (spec §11). */
private val TEAM = listOf(
    "Taghle Ely Abeily", "Mokhtar Sidi Bouya", "Ematt Ahmed El Hadi", "Mokhtar Ethman", "El Hassen Salem Oumeiry",
    "Essalme Abdallahi", "Noura Salem", "Hindou Limam", "Nanna Marrakchi",
)

/** E9 → "À propos" (T6.5): version, team, licences, disclaimer. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold(
        title = stringResource(R.string.about_title),
        subtitle = "MUAC-Scan " + BuildConfig.VERSION_NAME + (if (BuildConfig.SYNC_AVAILABLE) " · sync" else " · offline"),
        onBack = onBack, backLabel = stringResource(R.string.back),
        pict = R.drawable.pict_ok,
    ) {
        Notice(stringResource(R.string.disclaimer), MaterialTheme.colorScheme.error, R.drawable.pict_hold_still)
        SectionCard(title = stringResource(R.string.about_team), pict = R.drawable.pict_child_calm) {
            Text(stringResource(R.string.about_supnum), style = MaterialTheme.typography.bodyMedium)
            TEAM.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
        }
        SectionCard(title = stringResource(R.string.about_licences), pict = R.drawable.pict_card) {
            Text(stringResource(R.string.about_app_licence), style = MaterialTheme.typography.bodyMedium)
            THIRD_PARTY.forEach { (name, licence) -> Text("• $name — $licence", style = MaterialTheme.typography.bodyMedium) }
            Text(SQLCIPHER_NOTICE, style = MaterialTheme.typography.bodySmall, color = Brand.InkSoft)
        }
    }
}
