package speedtrack.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import speedtrack.logic.SpeedUnit

/**
 * The three tabs, as on iOS: the speed, the saved journeys, and Settings, which holds the unit
 * since Marc's word of 2026-12-01, and the map, which every map of the app shows, with the
 * countries of [countryMaps] for OpenStreetMap. Location follows the activity, not the tab: it goes
 * on while another tab shows, as on iOS, and off screen only while a path is recorded.
 */
@Composable
fun SpeedtrackApp(monitor: SpeedMonitor, settings: Settings, countryMaps: CountryMapStore) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        var unit by remember { mutableStateOf(settings.unit) }
        var map by remember { mutableStateOf(settings.map) }
        var tab by rememberSaveable { mutableStateOf(Tab.Speed) }
        // Each tab keeps its place while another shows, such as the page open in Settings, as on iOS.
        val places = rememberSaveableStateHolder()
        // Back leads from another tab to the speed, and from there out of the app, as in Android's
        // own apps. A page open in a tab takes it first, being the inner one.
        BackHandler(enabled = tab != Tab.Speed) { tab = Tab.Speed }
        CompositionLocalProvider(LocalMapChoice provides map, LocalCountryMaps provides countryMaps.readyFiles) {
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
                    places.SaveableStateProvider(tab.name) {
                        when (tab) {
                            Tab.Speed -> SpeedScreen(monitor, unit)
                            Tab.Journeys -> JourneysScreen(monitor.journeys, unit)
                            Tab.Settings -> SettingsTab(
                                unit,
                                chooseUnit = {
                                    unit = it
                                    settings.unit = it
                                },
                                map,
                                chooseMap = {
                                    map = it
                                    settings.map = it
                                },
                                countryMaps,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class Tab(val title: String, val icon: Int) {
    Speed("Speed", R.drawable.tab_speed),
    Journeys("Journeys", R.drawable.tab_journeys),
    Settings("Settings", R.drawable.tab_settings),
}

/** The title at the top of a tab, as iOS's large navigation title. */
@Composable
fun TabTitle(title: String) {
    Text(title, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineMedium)
}

/**
 * A page that a tab opens, as iOS pushes one onto the tab's navigation stack: an arrow back beside
 * its title, and its [actions] at the other end, as in iOS's toolbar, above its content. The
 * system's back gesture leaves it too, before back reaches the tabs.
 */
@Composable
fun Page(
    title: String,
    back: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) {
                Icon(painterResource(R.drawable.arrow_back), contentDescription = "Back")
            }
            Text(
                title,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        content()
    }
}

/**
 * The speed, its unit, the line that says why a speed may be missing, the top speed of the day and
 * the instruments under them, and below them the place of the map, with the tracking buttons.
 */
@Composable
private fun SpeedScreen(monitor: SpeedMonitor, unit: SpeedUnit) {
    // Read, so that every fix and every second redraws.
    monitor.fixes
    val now = monitor.now
    val shown = monitor.speedometer.shown(`in` = unit, at = now)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    // The numbers and the map always get the same height, by Marc's word of 2026-11-18: on a short or
    // wide screen the speed shrinks, not the map.
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // The speed takes the room that is left and shrinks to it, so a pace, which is wider,
            // never pushes the lines below. Grey marks the last speed measured, and the line below
            // says why no current one comes in.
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
            // The instruments' row belongs to the numbers, so it too takes room from the speed. It
            // shows on every trip, by Marc's word of 2026-12-05, which replaced airplane mode.
            InstrumentPanel(
                monitor.instruments.shown(`in` = unit, at = now, locale = LocalLocale.current.platformLocale),
                Modifier.padding(top = 8.dp),
            )
        }
        // The map chosen in Settings, which follows the position and draws the path being tracked.
        // The tracking buttons act on the path, so they sit on it, within the thumb's reach, as
        // high above its bottom edge as on iOS, clear of Google's logo and notices in its bottom
        // corners.
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            ChosenMap(
                fix = monitor.location,
                speed = monitor.speedometer.latest.metersPerSecond,
                route = monitor.route,
                modifier = Modifier.fillMaxSize(),
            )
            TrackingControls(monitor, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}
