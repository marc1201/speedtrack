package speedtrack.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import java.util.concurrent.Executor
import speedtrack.logic.Journey
import speedtrack.logic.JourneyStore

/**
 * The saved journeys for the screen, as App/JourneyLibrary.swift. The process has one, in
 * [SpeedMonitor], with the one [JourneyStore]: Stop saves into it and the Journeys tab lists it, so
 * that a journey saved shows there at once. It reads the files when the Journeys tab first shows,
 * not at launch, as on iOS: on [reader], off the main thread, and it shows what it read on [main],
 * the main thread, where everything else here runs.
 */
class JourneyLibrary(
    private val store: JourneyStore,
    private val reader: Executor,
    private val main: Executor,
) {
    /** Newest first. */
    var journeys by mutableStateOf(emptyList<Journey>())
        private set

    /** False until the files have been read, so that the list does not say "none" too early. */
    var isLoaded by mutableStateOf(false)
        private set

    /** Whether the tab says that there are no journeys: only once the files have been read. */
    val hasNone: Boolean
        get() = isLoaded && journeys.isEmpty()

    private var isLoading = false

    /** The journeys deleted while the files are read, which the reading may still find. */
    private val deletedWhileLoading = mutableSetOf<UUID>()

    fun load() {
        if (isLoaded || isLoading) return
        isLoading = true
        reader.execute {
            val found = store.load()
            main.execute {
                // A journey saved while the files were read stays, whether or not they included it.
                // One deleted meanwhile stays gone, though they may include it, where iOS would
                // list it again.
                val foundIds = found.map { it.id }.toSet()
                journeys = (journeys.filter { it.id !in foundIds } + found.filter { it.id !in deletedWhileLoading })
                    .sortedByDescending { it.startedAt }
                deletedWhileLoading.clear()
                isLoaded = true
                isLoading = false
            }
        }
    }

    /**
     * Writes [journey]'s file, and then lists it first.
     *
     * @throws Exception as [JourneyStore.save] does, when the file could not be written. The list
     *   then stays as it was.
     */
    fun save(journey: Journey) {
        store.save(journey)
        journeys = listOf(journey) + journeys
    }

    /** Removes [journey]'s file, and nothing else, and leaves it in the list if that failed. */
    fun delete(journey: Journey) {
        try {
            store.delete(journey)
        } catch (_: Exception) {
            return
        }
        journeys = journeys.filter { it.id != journey.id }
        if (isLoading) deletedWhileLoading += journey.id
    }
}
