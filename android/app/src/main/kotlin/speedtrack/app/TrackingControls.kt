package speedtrack.app

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The buttons that start, pause, resume and stop the path, as App/TrackingControls.swift, by Marc's
 * word of 2026-12-05. They sit on the map, which draws the path. Start, Pause and Resume are one
 * button that stays in the middle, so the button under the finger never turns into Stop. Stop is
 * small, at the edge, and asks first whether to save the path as a journey or remove it.
 *
 * From Android 13 on, the first Start of a run also asks whether the app may show notifications,
 * after saying why. Recording starts at the tap and goes on whatever the answer.
 */
@Composable
fun TrackingControls(monitor: SpeedMonitor, modifier: Modifier = Modifier) {
    val route = monitor.route
    val shown = controlsShown(route.state, monitor.access)
    var confirmsStop by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var explainsNotifications by remember { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) monitor.notificationsAllowed()
    }
    Box(modifier.fillMaxWidth()) {
        Button(
            onClick = {
                when (shown.button) {
                    TrackingButton.Start -> {
                        monitor.startTracking()
                        explainsNotifications = monitor.asksForNotifications()
                    }
                    TrackingButton.Pause -> monitor.pauseTracking()
                    TrackingButton.Resume -> monitor.resumeTracking()
                }
            },
            modifier = Modifier.align(Alignment.Center).semantics { contentDescription = shown.button.spokenLabel },
            enabled = shown.isEnabled,
        ) {
            Icon(painterResource(shown.button.icon), contentDescription = null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(shown.button.label, maxLines = 1)
        }
        if (shown.showsStop) {
            FilledTonalIconButton(
                onClick = { confirmsStop = true },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
            ) {
                Icon(
                    painterResource(R.drawable.track_stop),
                    contentDescription = "Stop tracking",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (confirmsStop) {
        val question = stopQuestion(route.hasPath)
        AlertDialog(
            onDismissRequest = { confirmsStop = false },
            // One above the other, as iOS lists them, so that the long labels need not share a line.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (question.offersSave) {
                        TextButton(onClick = {
                            confirmsStop = false
                            saveFailed = !monitor.saveJourney()
                        }) { Text("Save the journey") }
                    }
                    TextButton(
                        onClick = {
                            confirmsStop = false
                            monitor.stopTracking()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Remove the path") }
                    TextButton(onClick = { confirmsStop = false }) { Text("Cancel") }
                }
            },
            title = { Text("Stop tracking?") },
            text = { Text(question.message) },
        )
    }
    if (saveFailed) {
        AlertDialog(
            onDismissRequest = { saveFailed = false },
            confirmButton = { TextButton(onClick = { saveFailed = false }) { Text("OK") } },
            title = { Text("The journey could not be saved") },
            // iOS's text. Where Google's map cannot show, the path stays in memory all the same.
            text = { Text("The path stays on the map, so you can try again.") },
        )
    }
    if (explainsNotifications) {
        AlertDialog(
            onDismissRequest = { explainsNotifications = false },
            confirmButton = {
                TextButton(onClick = {
                    explainsNotifications = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text("Continue") }
            },
            title = { Text("Notifications") },
            text = {
                Text(
                    "While you track a route, Speedtrack records the path you take also when the app is not " +
                        "on screen, and a notification says so meanwhile. Android asks next whether the app may " +
                        "show it. Tracking works either way.",
                )
            },
        )
    }
}

/** The symbols of iOS's buttons, drawn after record.circle, pause.fill and play.fill. */
private val TrackingButton.icon: Int
    get() = when (this) {
        TrackingButton.Start -> R.drawable.track_start
        TrackingButton.Pause -> R.drawable.track_pause
        TrackingButton.Resume -> R.drawable.track_resume
    }
