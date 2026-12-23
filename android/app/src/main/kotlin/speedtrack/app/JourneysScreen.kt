package speedtrack.app

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import speedtrack.logic.Journey
import speedtrack.logic.SpeedUnit

/**
 * The second tab, as App/JourneysView.swift: the journeys saved at Stop, by Marc's word of
 * 2026-12-05, "add the option to locally save your tracked journeys", newest first. A tap opens one
 * on a page of its own, and deleting one, in the list or on its page, asks first. Nothing here
 * sends, shares or exports a journey: that is Marc's decision, which he has not made.
 */
@Composable
fun JourneysScreen(library: JourneyLibrary, unit: SpeedUnit) {
    // The files are read when the tab first shows, not at launch, as on iOS.
    LaunchedEffect(library) { library.load() }
    val context = LocalContext.current
    val dates = remember(context) { PhoneDates(context) }
    val locale = LocalLocale.current.platformLocale
    // The open journey's id, which alone of it goes into the state that Android keeps when it
    // recreates the app, so that the page is open again once the files are read.
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Journey?>(null) }
    // Kept here, so that the list is where it was when the page closes, as on iOS.
    val list = rememberLazyListState()
    val open = library.journeys.firstOrNull { it.id.toString() == openId }
    if (open != null) {
        JourneyPage(
            open,
            journeyDetail(open, unit, locale, dates),
            back = { openId = null },
            delete = { deleting = open },
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            TabTitle("Journeys")
            if (library.hasNone) {
                NoJourneys(Modifier.weight(1f))
            } else {
                LazyColumn(Modifier.weight(1f), state = list) {
                    items(library.journeys, key = { it.id.toString() }) { journey ->
                        JourneyListRow(
                            journeyRow(journey, unit, locale, dates),
                            open = { openId = journey.id.toString() },
                            delete = { deleting = journey },
                        )
                    }
                }
            }
        }
    }
    deleting?.let { journey ->
        // iOS's question, since nothing can bring a journey back, with "this phone" for "this
        // iPhone".
        DeletionQuestion(
            title = "Delete this journey?",
            text = "It is removed from this phone and cannot be brought back.",
            cancel = { deleting = null },
            delete = {
                deleting = null
                // The page closes, as on iOS, and a journey whose file could not be removed stays
                // in the list under it.
                library.delete(journey)
                openId = null
            },
        )
    }
}

/** What the tab shows once the files are read and no journey is saved, as on iOS. */
@Composable
private fun NoJourneys(modifier: Modifier = Modifier) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp),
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

/**
 * A journey in the list: when it started, and under it how far and how fast it went, as on iOS. A
 * tap opens its page. Where iOS deletes after a swipe, the row has a button of its own, which a
 * screen reader reaches as well.
 */
@Composable
private fun JourneyListRow(row: JourneyRow, open: () -> Unit, delete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = open)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.started, style = MaterialTheme.typography.bodyLarge)
            Text(row.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DeleteButton(delete)
    }
}

/** Delete, as iOS's button with the symbol trash. It only asks: [DeletionQuestion] deletes. */
@Composable
private fun DeleteButton(delete: () -> Unit) {
    IconButton(onClick = delete) {
        Icon(painterResource(R.drawable.trash), contentDescription = "Delete")
    }
}

/**
 * One journey, as App/JourneysView.swift's JourneyDetail: the day it started as the title, with
 * Delete beside it, its map, and under it when it ran, how far it went and how fast.
 */
@Composable
private fun JourneyPage(journey: Journey, detail: JourneyDetail, back: () -> Unit, delete: () -> Unit) {
    // A saved journey does not change, so its path and area are worked out once.
    val route = remember(journey) { journey.route }
    val area = remember(journey) { journey.area }
    Page(detail.title, back, actions = { DeleteButton(delete) }) {
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The journey's path on the map chosen in Settings, over the whole of its area, with no
            // position.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                ChosenMap(fix = null, speed = null, route = route, modifier = Modifier.fillMaxSize(), area = area)
            }
            Facts(detail.facts)
        }
    }
}

/**
 * The facts under the map, as iOS's grid lays them out: the titles in grey, in a column as wide as
 * the widest of them, and beside each its value, in digits of one width, which may wrap.
 */
@Composable
private fun Facts(facts: List<Pair<String, String>>) {
    val style = MaterialTheme.typography.bodyLarge
    val measurer = rememberTextMeasurer()
    val titleWidth = with(LocalDensity.current) { facts.maxOf { measurer.measure(it.first, style).size.width }.toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((title, value) in facts) {
            // A screen reader reads each title with its value.
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    title,
                    Modifier.width(titleWidth),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = false,
                    style = style,
                )
                Text(value, Modifier.weight(1f), style = style.copy(fontFeatureSettings = "tnum"))
            }
        }
    }
}

/**
 * Asks before something is deleted, as iOS asks in a confirmation dialog with a destructive Delete:
 * [title] and [text], with Delete in red and Cancel. A saved journey asks with it, and so does a
 * country's map in Settings.
 */
@Composable
fun DeletionQuestion(title: String, text: String, cancel: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        confirmButton = {
            TextButton(
                onClick = delete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } },
        title = { Text(title) },
        text = { Text(text) },
    )
}

/**
 * Dates as the phone writes them, as iOS's `formatted(date: .abbreviated, …)` writes them on the
 * iPhone: in the phone's language and time zone, the month abbreviated and the year in full, and
 * the time by the phone's choice of a 12- or 24-hour clock. Settings writes a pause of the map
 * server with it too.
 */
class PhoneDates(private val context: Context) : DateLabels {
    override fun day(millisSince1970: Long): String = DateUtils.formatDateTime(context, millisSince1970, dayFlags)

    override fun dayAndTime(millisSince1970: Long): String =
        DateUtils.formatDateTime(context, millisSince1970, dayFlags or DateUtils.FORMAT_SHOW_TIME)
}

private const val dayFlags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH
