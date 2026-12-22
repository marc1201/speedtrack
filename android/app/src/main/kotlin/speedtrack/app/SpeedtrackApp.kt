package speedtrack.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import speedtrack.logic.SpeedUnit

/** The two tabs, as on iOS: the speed, and Settings, which holds the unit since Marc's word of 2026-12-01. */
@Composable
fun SpeedtrackApp(monitor: SpeedMonitor, settings: Settings) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        var unit by remember { mutableStateOf(settings.unit) }
        var tab by rememberSaveable { mutableStateOf(Tab.Speed) }
        Scaffold(
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach {
                        NavigationBarItem(
                            selected = tab == it,
                            onClick = { tab = it },
                            icon = { Icon(painterResource(it.icon), contentDescription = null) },
                            label = { Text(it.title) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    Tab.Speed -> SpeedScreen(monitor, unit)
                    Tab.Settings -> SettingsScreen(unit) {
                        unit = it
                        settings.unit = it
                    }
                }
            }
        }
    }
}

private enum class Tab(val title: String, val icon: Int) {
    Speed("Speed", R.drawable.tab_speed),
    Settings("Settings", R.drawable.tab_settings),
}

/**
 * The speed, its unit, the line that says why a speed may be missing, the top speed of the day, and
 * the instruments under them.
 */
@Composable
private fun SpeedScreen(monitor: SpeedMonitor, unit: SpeedUnit) {
    // Read, so that every fix and every second redraws.
    monitor.fixes
    val now = monitor.now
    val shown = monitor.speedometer.shown(`in` = unit, at = now)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The speed takes the room that is left and shrinks to it, so a pace, which is wider, never
        // pushes the lines below. Grey marks the last speed measured, and the line below says why
        // no current one comes in.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicText(
                text = shown.label,
                style = MaterialTheme.typography.displayLarge.copy(
                    color = if (shown.isCurrent) MaterialTheme.colorScheme.onSurface else secondary,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 220.sp),
            )
        }
        Text(unit.title, style = MaterialTheme.typography.headlineSmall, color = secondary)
        Text(
            monitor.access.message(`for` = monitor.speedometer.latest, at = now),
            style = MaterialTheme.typography.bodyLarge,
            color = secondary,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            monitor.speedometer.topSpeedLine(`in` = unit, at = now),
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            color = secondary,
            maxLines = 1,
        )
        // The instruments' row belongs to the numbers, so it too takes room from the speed. It shows
        // on every trip, by Marc's word of 2026-12-05, which replaced airplane mode.
        InstrumentPanel(
            monitor.instruments.shown(`in` = unit, at = now, locale = LocalLocale.current.platformLocale),
            Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.weight(0.4f))
    }
}

/** What the app is, the unit, and the links that App Review asks of the iOS app too. */
@Composable
private fun SettingsScreen(unit: SpeedUnit, choose: (SpeedUnit) -> Unit) {
    val uri = LocalUriHandler.current
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            "Speedtrack is an open source project. Its code is public on GitHub under the MIT License, so " +
                "anyone can read how it works, report a problem or suggest a change.",
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        TextButton(onClick = { uri.openUri(ProjectPage.repository) }, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text("Speedtrack on GitHub")
        }
        Text(
            "Made for train and plane travel, and also for walking, running and cycling. Do not use it while driving.",
            style = MaterialTheme.typography.bodySmall,
            color = secondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text("Speed", style = MaterialTheme.typography.titleSmall, color = secondary, modifier = Modifier.padding(horizontal = 16.dp))
        Column(Modifier.selectableGroup()) {
            SpeedUnit.allCases.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = option == unit, role = Role.RadioButton) { choose(option) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    RadioButton(selected = option == unit, onClick = null)
                    Text(option.title, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        HorizontalDivider()
        TextButton(onClick = { uri.openUri(ProjectPage.privacyPolicy) }, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text("Privacy policy")
        }
        TextButton(onClick = { uri.openUri(ProjectPage.support) }, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text("Help and contact")
        }
    }
}

/**
 * The app's pages in its public repository, the same as the iOS app's. The browser opens them on a
 * tap, and the app itself requests nothing there.
 */
private object ProjectPage {
    const val repository = "https://github.com/marc1201/speedtrack"
    const val privacyPolicy = "$repository/blob/main/PRIVACY.md"
    const val support = "$repository/blob/main/SUPPORT.md"
}
