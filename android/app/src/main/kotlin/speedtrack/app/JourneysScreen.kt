package speedtrack.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * The second tab, as App/JourneysView.swift shows it while no journey is saved. Tracking under
 * Speed saves journeys since work package 5 of ANDROID.md, and this tab lists them from package 6
 * on; until then it shows only this.
 */
@Composable
fun JourneysScreen() {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        TabTitle("Journeys")
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(
                painterResource(R.drawable.tab_journeys),
                contentDescription = null,
                Modifier.size(48.dp),
                tint = secondary,
            )
            Text("No journeys yet", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(
                "Start tracking under Speed. When you stop, save the journey to keep it here, on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
