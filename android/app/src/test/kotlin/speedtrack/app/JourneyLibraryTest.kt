package speedtrack.app

import java.io.File
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import speedtrack.logic.Date
import speedtrack.logic.Journey
import speedtrack.logic.JourneyStore

class JourneyLibraryTest {
    /** Runs what it is given only when told, as the thread that reads and the main thread would. */
    private class Queue : Executor {
        private val tasks = mutableListOf<Runnable>()

        override fun execute(command: Runnable) {
            tasks += command
        }

        fun run() {
            while (tasks.isNotEmpty()) tasks.removeAt(0).run()
        }
    }

    private val reader = Queue()
    private val main = Queue()

    /**
     * The journey of a [recordedRoute] that started [minutes] after [startTime] and stopped half a
     * minute later.
     */
    private fun journey(minutes: Int): Journey {
        val start = startTime + minutes * 60
        return assertNotNull(Journey(route = recordedRoute(startingAt = start), endedAt = Date(start + 30)))
    }

    /** Runs [body] with a store of its own, in [inTemporaryFolder], whose folder is not made yet. */
    private fun <T> inTemporaryStore(body: (JourneyStore) -> T): T =
        inTemporaryFolder { root -> body(JourneyStore(File(root, journeysFolder))) }

    /** The names of the files in the store's folder, sorted. */
    private fun files(store: JourneyStore): List<String> = store.directory.list()?.sorted() ?: emptyList()

    private fun fileName(journey: Journey) = "${journey.id.toString().uppercase()}.json"

    /**
     * The files are read off the main thread and listed newest first, and a new journey goes on
     * top.
     */
    @Test
    fun theListIsNewestFirst() = inTemporaryStore { store ->
        val (first, second, third) = listOf(journey(0), journey(10), journey(20))
        for (journey in listOf(second, third, first)) store.save(journey)
        val library = JourneyLibrary(store, reader, main)
        library.load()
        assertEquals(emptyList(), library.journeys)
        reader.run()
        assertEquals(emptyList(), library.journeys)
        main.run()
        assertEquals(listOf(third, second, first), library.journeys)
        val fourth = journey(30)
        library.save(fourth)
        assertEquals(listOf(fourth, third, second, first), library.journeys)
        // The files are read once, when the tab first shows.
        library.load()
        assertEquals(listOf(fourth, third, second, first), library.journeys)
        reader.run()
        main.run()
        assertEquals(listOf(fourth, third, second, first), library.journeys)
    }

    /**
     * A journey saved while the files are read stays in the list, once, whether the files read
     * include it or not.
     */
    @Test
    fun aJourneySavedWhileTheFilesAreReadStays() = inTemporaryStore { store ->
        val old = journey(0)
        store.save(old)
        val library = JourneyLibrary(store, reader, main)
        library.load()
        // Saved before the files are read, so they include it.
        val included = journey(10)
        library.save(included)
        reader.run()
        // Saved after they were read, so they do not.
        val missed = journey(20)
        library.save(missed)
        assertEquals(listOf(missed, included), library.journeys)
        main.run()
        assertEquals(listOf(missed, included, old), library.journeys)
        assertTrue(library.isLoaded)
    }

    /** A journey deleted while the files are read stays gone, though they may include it. */
    @Test
    fun aJourneyDeletedWhileTheFilesAreReadStaysGone() = inTemporaryStore { store ->
        val old = journey(0)
        store.save(old)
        val library = JourneyLibrary(store, reader, main)
        library.load()
        val deleted = journey(10)
        library.save(deleted)
        reader.run()
        library.delete(deleted)
        main.run()
        assertEquals(listOf(old), library.journeys)
        assertEquals(listOf(fileName(old)), files(store))
    }

    /** A library that has read the files of [store]. */
    private fun loaded(store: JourneyStore): JourneyLibrary {
        val library = JourneyLibrary(store, reader, main)
        library.load()
        reader.run()
        main.run()
        return library
    }

    /** Deleting removes that journey's file and row, and nothing else. */
    @Test
    fun deletingRemovesThatJourneyAlone() = inTemporaryStore { store ->
        val (first, second, third) = listOf(journey(0), journey(10), journey(20))
        for (journey in listOf(first, second, third)) store.save(journey)
        val library = loaded(store)
        library.delete(second)
        assertEquals(listOf(third, first), library.journeys)
        assertEquals(listOf(first, third).map { fileName(it) }.sorted(), files(store))
    }

    /** A journey whose file could not be removed stays in the list, and its file stays too. */
    @Test
    fun aJourneyStaysListedIfItsFileCannotBeRemoved() = inTemporaryStore { store ->
        val (kept, blocked) = listOf(journey(0), journey(10))
        store.save(kept)
        store.save(blocked)
        val library = loaded(store)
        // A folder that holds a file, where the journey's file should be, cannot be removed.
        val file = File(store.directory, fileName(blocked))
        assertTrue(file.delete())
        assertTrue(File(file, "inside").mkdirs())
        library.delete(blocked)
        assertEquals(listOf(blocked, kept), library.journeys)
        assertTrue(File(file, "inside").isDirectory)
        assertEquals(listOf(blocked, kept).map { fileName(it) }.sorted(), files(store))
        // Once the folder is gone, the journey's file counts as removed, as on iOS.
        assertTrue(file.deleteRecursively())
        library.delete(blocked)
        assertEquals(listOf(kept), library.journeys)
    }

    /** The tab says that there are no journeys only once the files are read and none is left. */
    @Test
    fun noneIsSaidOnlyOnceTheFilesAreRead() = inTemporaryStore { store ->
        val library = JourneyLibrary(store, reader, main)
        assertFalse(library.hasNone)
        library.load()
        reader.run()
        assertFalse(library.hasNone)
        // A folder that was never made holds no journey.
        main.run()
        assertTrue(library.hasNone)
        val journey = journey(0)
        library.save(journey)
        assertFalse(library.hasNone)
        library.delete(journey)
        assertTrue(library.hasNone)
    }
}
