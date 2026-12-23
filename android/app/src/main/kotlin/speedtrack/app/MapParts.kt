package speedtrack.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Parcelable
import android.util.SparseArray
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.withContext
import speedtrack.logic.GeoBox
import speedtrack.logic.OverviewMap
import speedtrack.logic.RouteTrack

// What Google's map and the MapLibre maps share on screen, as App/MapParts.swift has it on iOS.

/**
 * The map chosen in Settings, which SpeedtrackApp provides, as iOS's ChosenMap reads its setting.
 */
val LocalMapChoice = compositionLocalOf { MapChoice.default }

/**
 * The files of the countries downloaded for OpenStreetMap, which SpeedtrackApp provides from the
 * process's CountryMapStore, as iOS's ChosenMap reads them from its store.
 */
val LocalCountryMaps = compositionLocalOf { emptyList<File>() }

/**
 * The map under the speed and on a saved journey's page, as App/MapParts.swift's ChosenMap: the one
 * chosen in Settings, where it can show. Where Google's map cannot, the outlines take its place,
 * with a note that says why. OpenStreetMap draws the countries downloaded over the outlines. [fix]
 * is the newest fix and [speed] its speed in metres per second. Given an [area], as for a saved
 * journey, the map shows that area, no position.
 */
@Composable
fun ChosenMap(
    fix: MapFix?,
    speed: Double?,
    route: RouteTrack,
    modifier: Modifier = Modifier,
    area: GeoBox? = null,
) {
    val context = LocalContext.current
    val chosen = LocalMapChoice.current
    // Each file as its file:// URL, as Swift's absoluteString writes it, which LibreStyle expects.
    val files = LocalCountryMaps.current
    val countries = remember(files) { files.map { Uri.fromFile(it).toString() } }
    var shown by remember(chosen, countries) { mutableStateOf(shownMap(chosen, context, countries)) }
    // Google Play services can be turned off, on or updated while the app is off screen.
    LifecycleStartEffect(chosen, context, countries) {
        shown = shownMap(chosen, context, countries)
        onStopOrDispose {}
    }
    when (shown.map) {
        MapChoice.Google -> PositionMap(fix, speed, route, area, modifier)
        MapChoice.Outlines, MapChoice.OpenStreetMap ->
            LibreMap(fix, speed, route, area, shown.note, shown.countries, modifier)
    }
}

/** The map that shows for [chosen] in this build on this phone, with these [countries] downloaded. */
private fun shownMap(chosen: MapChoice, context: Context, countries: List<String>): ShownMap = shownMap(
    chosen,
    hasKey = mapsKey(context).isNotEmpty(),
    playServices = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context),
    countries = countries,
)

/** The build's Maps key, from its manifest, where Google's map reads it: empty in a build without. */
private fun mapsKey(context: Context): String {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
    }
    return info.metaData?.getString("com.google.android.geo.API_KEY").orEmpty()
}

/**
 * The built-in overview, null until it is read: now, so that a lost signal or the first view of the
 * outlines does not wait for it, as on iOS, off the main thread, and once in the process, because
 * OverviewMap.bundled keeps what it read.
 */
@Composable
fun rememberOverview(): OverviewMap? {
    val context = LocalContext.current
    var overview by remember { mutableStateOf<OverviewMap?>(null) }
    LaunchedEffect(Unit) {
        overview = withContext(Dispatchers.IO) {
            OverviewMap.bundled { context.assets.open("OverviewMap.dat").use { it.readBytes() } }
        }
    }
    return overview
}

/**
 * What lies on a map, as on iOS: a [note] at the top, and once the user has moved the map, the
 * button that makes it follow the position again, where [showsFollow].
 */
@Composable
fun BoxScope.MapOverlays(note: String?, showsFollow: Boolean, follow: () -> Unit) {
    if (note != null) MapNote(note, Modifier.align(Alignment.TopStart))
    if (showsFollow) {
        FilledTonalIconButton(onClick = follow, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(44.dp)) {
            Icon(painterResource(R.drawable.follow), contentDescription = "Follow my position")
        }
    }
}

/** A short note at the top of the map, as iOS's MapCaption. */
@Composable
private fun MapNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .padding(8.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium,
    )
}

/**
 * Holds a map's view, and never saves its state or that of the views inside it, nor takes one back,
 * so that nothing of a map goes into the state that Android keeps outside the process when it
 * recreates the app: not its camera, not the position, not whether it follows. No layout names it,
 * so it lacks the constructors that layouts need.
 */
@SuppressLint("ViewConstructor")
class UnsavedFrame(map: View) : FrameLayout(map.context) {
    init {
        addView(map)
    }

    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {}

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {}
}

/**
 * Passes the screen's lifecycle on to a map's [view], which needs it, through its six calls, with
 * no saved state, and takes the view down when the map leaves the screen. Google's and MapLibre's
 * views have the same six, in classes that share no type.
 */
@Composable
fun MapViewLifecycle(
    view: View,
    create: () -> Unit,
    start: () -> Unit,
    resume: () -> Unit,
    pause: () -> Unit,
    stop: () -> Unit,
    destroy: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        val forward = LifecycleSteps { event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> create()
                Lifecycle.Event.ON_START -> start()
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                Lifecycle.Event.ON_DESTROY -> destroy()
                Lifecycle.Event.ON_ANY -> {}
            }
        }
        lifecycle.addObserver(forward)
        onDispose {
            lifecycle.removeObserver(forward)
            forward.moveTo(Lifecycle.State.DESTROYED)
        }
    }
}

/** Steps a map's view through each state between the one it is in and the screen's, in order. */
private class LifecycleSteps(private val step: (Lifecycle.Event) -> Unit) : LifecycleEventObserver {
    private var state = Lifecycle.State.INITIALIZED

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) = moveTo(event.targetState)

    fun moveTo(target: Lifecycle.State) {
        while (state < target) {
            // A view once taken down never comes back.
            val event = Lifecycle.Event.upFrom(state) ?: return
            step(event)
            state = event.targetState
        }
        while (state > target) {
            val event = Lifecycle.Event.downFrom(state)
            if (event == null) {
                // One that never came up has nothing to take down.
                state = Lifecycle.State.DESTROYED
                return
            }
            step(event)
            state = event.targetState
        }
    }
}
