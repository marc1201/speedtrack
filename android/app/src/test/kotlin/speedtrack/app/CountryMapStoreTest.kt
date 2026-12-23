package speedtrack.app

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import speedtrack.logic.CountryMap
import speedtrack.logic.Date

/**
 * The downloads of CountryMapStore, against a map server of the test's own on 127.0.0.1, the JDK's
 * HttpServer, with a small file and a list entry of its own: never maps.1201.de, whose budget is for
 * users. The test's thread stands in for the main thread and runs what the downloads hand to it.
 */
class CountryMapStoreTest {
    /** The file on the test's server, large enough for a download to take several blocks. */
    private val content = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val map = CountryMap(
        name = "testland-20261223.pmtiles",
        bytes = content.size.toLong(),
        sha256 = sha256(content),
        title = "Testland",
    )

    /** What the server answers, which each test sets, and the requests that reached it. */
    @Volatile private var answer: (HttpExchange) -> Unit = { it.send(404) }
    private val requests = CopyOnWriteArrayList<Request>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val headers = exchange.requestHeaders.entries.associate { (name, values) ->
                name.lowercase() to values.joinToString(",")
            }
            requests += Request(exchange.requestMethod, exchange.requestURI.toString(), headers)
            try {
                answer(exchange)
            } finally {
                exchange.close()
            }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}/"

    /** The headers that the JDK's HttpURLConnection adds by itself, as Android's adds its own. */
    private val platformHeaders = setOf("accept", "cache-control", "connection", "host", "pragma")

    private val main = LinkedBlockingQueue<Runnable>()

    @Volatile private var clock = Date(startTime)

    private val delays = mutableListOf<Pair<Long, Runnable>>()

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    @AfterTest
    fun stopServer() = server.stop(0)

    private fun store(
        folder: File,
        maps: List<CountryMap> = listOf(map),
        dataSaver: Boolean = false,
        address: String = base,
    ) = CountryMapStore(
        maps = maps,
        directory = File(folder, "Maps"),
        server = address,
        main = Executor { main.put(it) },
        later = { delay, task -> delays += delay to task },
        dataSaverOn = { dataSaver },
        now = { clock },
    )

    private fun part(folder: File) = File(folder, "Maps/${map.name}.part")

    /** The part, in a maps folder made before the store finds it, as a download that broke off leaves it. */
    private fun leftPart(folder: File): File {
        File(folder, "Maps").mkdirs()
        return part(folder)
    }

    /** Runs what the download hands to the main thread until [done] holds, within 10 seconds. */
    private fun runMainUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < deadline) { "the download did not get there within 10 seconds" }
            main.poll(20, TimeUnit.MILLISECONDS)?.run()
        }
    }

    /** The state that the download ends in. */
    private fun ended(store: CountryMapStore): CountryMapStore.State {
        runMainUntil { store.state(map) !is CountryMapStore.State.Downloading }
        return store.state(map)
    }

    @Test
    fun aDownloadBecomesTheMapOnceItsSizeAndHashMatch() {
        inTemporaryFolder { folder ->
            answer = { it.send(200, content) }
            val store = store(folder)
            assertEquals(CountryMapStore.State.Absent, store.state(map))
            store.download(map)
            assertEquals(CountryMapStore.State.Downloading(0.0), store.state(map))
            assertEquals(CountryMapStore.State.Ready, ended(store))
            assertContentEquals(content, store.file(map).readBytes())
            assertFalse(part(folder).exists())
            assertEquals(listOf(store.file(map)), store.readyFiles)
            val request = requests.single()
            assertEquals("GET", request.method)
            assertEquals("/${map.name}", request.path)
            // The app's own header is the fixed User-Agent alone, which names no phone.
            assertEquals(mapOf("user-agent" to "Speedtrack"), request.headers - platformHeaders)
        }
    }

    @Test
    fun aBrokenDownloadAsksOnlyForTheRest() {
        inTemporaryFolder { folder ->
            leftPart(folder).writeBytes(content.copyOf(100_000))
            answer = { exchange ->
                val rest = content.copyOfRange(100_000, content.size)
                exchange.send(206, rest, mapOf("Content-Range" to "bytes 100000-299999/300000"))
            }
            val store = store(folder)
            // What a download that broke off left, as the app finds it when it starts.
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.stoppedMessage), store.state(map))
            store.download(map)
            assertEquals(CountryMapStore.State.Downloading(1.0 / 3), store.state(map))
            assertEquals(CountryMapStore.State.Ready, ended(store))
            assertContentEquals(content, store.file(map).readBytes())
            val request = requests.single()
            assertEquals(mapOf("user-agent" to "Speedtrack", "range" to "bytes=100000-"), request.headers - platformHeaders)
        }
    }

    /**
     * A download that breaks off keeps what arrived, and the next tap asks the server only for the
     * rest: here the server ends the connection after a third of the file.
     */
    @Test
    fun aDownloadThatBreaksOffKeepsWhatArrived() {
        inTemporaryFolder { folder ->
            answer = { exchange ->
                exchange.sendResponseHeaders(200, content.size.toLong())
                exchange.responseBody.write(content, 0, 100_000)
                exchange.responseBody.flush()
                // The exchange then closes short of its length, which ends the connection.
            }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.stoppedMessage), ended(store))
            assertContentEquals(content.copyOf(100_000), part(folder).readBytes())
            assertFalse(store.file(map).exists())
            answer = { exchange ->
                val rest = content.copyOfRange(100_000, content.size)
                exchange.send(206, rest, mapOf("Content-Range" to "bytes 100000-299999/300000"))
            }
            store.download(map)
            assertEquals(CountryMapStore.State.Ready, ended(store))
            assertContentEquals(content, store.file(map).readBytes())
            assertEquals(listOf(null, "bytes=100000-"), requests.map { it.headers["range"] })
        }
    }

    /** A server that sends the whole file for a Range request starts the part over. */
    @Test
    fun theWholeFileForARangeStartsThePartOver() {
        inTemporaryFolder { folder ->
            leftPart(folder).writeBytes(ByteArray(100_000) { 7 })
            answer = { it.send(200, content) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Ready, ended(store))
            assertContentEquals(content, store.file(map).readBytes())
            assertEquals("bytes=100000-", requests.single().headers["range"])
        }
    }

    /** A part that is whole already only needs its check, which the server's 416 asks for. */
    @Test
    fun aWholePartIsCheckedWhenTheServerHasNothingMore() {
        inTemporaryFolder { folder ->
            leftPart(folder).writeBytes(content)
            answer = { it.send(416, headers = mapOf("Content-Range" to "bytes */300000")) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Ready, ended(store))
            assertContentEquals(content, store.file(map).readBytes())
            assertEquals("bytes=300000-", requests.single().headers["range"])
        }
    }

    /**
     * A server whose budget is spent pauses downloads until the time it gives: no tap downloads
     * before then, the clock is read again at least every minute, and then a tap may download again.
     */
    @Test
    fun aPauseOfTheServerHoldsDownloadsBackUntilItsTime() {
        inTemporaryFolder { folder ->
            answer = { it.send(503, headers = mapOf("Retry-After" to "120")) }
            val store = store(folder)
            store.download(map)
            val until = clock.addingTimeInterval(120.0)
            assertEquals(CountryMapStore.State.Paused(until), ended(store))
            store.download(map)
            assertEquals(CountryMapStore.State.Paused(until), store.state(map))
            assertEquals(1, requests.size)
            val (first, look) = delays.removeAt(0)
            assertEquals(60_000L, first)
            clock = clock.addingTimeInterval(60.0)
            look.run()
            assertEquals(CountryMapStore.State.Paused(until), store.state(map))
            val (second, lookAgain) = delays.removeAt(0)
            assertEquals(60_000L, second)
            clock = until
            lookAgain.run()
            assertEquals(CountryMapStore.State.Absent, store.state(map))
            assertTrue(delays.isEmpty())
            assertTrue(requests.size == 1, "a download started by itself")
        }
    }

    @Test
    fun aFileWithAnotherHashIsRefusedAndRemoved() {
        inTemporaryFolder { folder ->
            val other = content.copyOf().also { it[0] = (it[0] + 1).toByte() }
            answer = { it.send(200, other) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.damagedMessage), ended(store))
            assertFalse(part(folder).exists())
            assertFalse(store.file(map).exists())
            assertEquals(emptyList(), store.readyFiles)
        }
    }

    /** An answer longer than the list's size is wrong, and goes before it fills the phone. */
    @Test
    fun anAnswerLongerThanTheFileIsRefusedAndRemoved() {
        inTemporaryFolder { folder ->
            answer = { it.send(200, content + ByteArray(1)) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.damagedMessage), ended(store))
            assertFalse(part(folder).exists())
            assertFalse(store.file(map).exists())
        }
    }

    /** A server that cannot be reached fails the download, and nothing is kept. */
    @Test
    fun anUnreachableServerFailsTheDownload() {
        inTemporaryFolder { folder ->
            // A port that was just free, on which nothing listens.
            val closed = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val store = store(folder, address = "http://127.0.0.1:$closed/")
            store.download(map)
            val failed = ended(store)
            assertTrue(failed is CountryMapStore.State.Failed && failed.message.startsWith("The download failed: "), "$failed")
            assertFalse(part(folder).exists())
            assertFalse(store.file(map).exists())
        }
    }

    /** Delete removes the map, which the maps then leave out, and asks the server nothing. */
    @Test
    fun aDeletedMapIsGone() {
        inTemporaryFolder { folder ->
            answer = { it.send(200, content) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Ready, ended(store))
            store.delete(map)
            assertEquals(CountryMapStore.State.Absent, store.state(map))
            assertFalse(store.file(map).exists())
            assertEquals(emptyList(), store.readyFiles)
            assertEquals(1, requests.size)
        }
    }

    /** The map server sends no redirect, and one is refused, never followed. */
    @Test
    fun aRedirectIsRefusedAndNotFollowed() {
        inTemporaryFolder { folder ->
            answer = { it.send(302, headers = mapOf("Location" to "${base}elsewhere/${map.name}")) }
            val store = store(folder)
            store.download(map)
            assertEquals(CountryMapStore.State.Failed("The map server answered 302."), ended(store))
            assertEquals(listOf("/${map.name}"), requests.map { it.path })
            assertFalse(part(folder).exists())
        }
    }

    /**
     * A cancel keeps nothing, also of what had arrived, once the download's thread has let go: here
     * when the server, which stalled, ends the connection.
     */
    @Test
    fun aCancelKeepsNothing() {
        inTemporaryFolder { folder ->
            val release = CountDownLatch(1)
            answer = { exchange ->
                exchange.sendResponseHeaders(200, content.size.toLong())
                exchange.responseBody.write(content, 0, 100_000)
                exchange.responseBody.flush()
                release.await(10, TimeUnit.SECONDS)
            }
            val store = store(folder)
            store.download(map)
            runMainUntil { (store.state(map) as? CountryMapStore.State.Downloading)?.fraction?.let { it > 0 } == true }
            store.cancel(map)
            assertEquals(CountryMapStore.State.Absent, store.state(map))
            release.countDown()
            runMainUntil { !part(folder).exists() }
            // Whatever the download hands on after the cancel changes nothing.
            repeat(10) { main.poll(20, TimeUnit.MILLISECONDS)?.run() }
            assertEquals(CountryMapStore.State.Absent, store.state(map))
            assertFalse(store.file(map).exists())
            assertEquals(emptyList(), store.readyFiles)
        }
    }

    /** Data Saver means no large downloads, as Low Data Mode does on iOS: nothing is asked. */
    @Test
    fun dataSaverHoldsADownloadBack() {
        inTemporaryFolder { folder ->
            val store = store(folder, dataSaver = true)
            store.download(map)
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.dataSaverMessage), store.state(map))
            assertTrue(requests.isEmpty())
        }
    }

    /**
     * When the app starts, the files of earlier lists go, a whole file counts as ready, as on iOS,
     * and a part as a download that stopped.
     */
    @Test
    fun theStartRemovesWhatTheListDoesNotName() {
        inTemporaryFolder { folder ->
            val maps = File(folder, "Maps").apply { mkdirs() }
            val other =
                CountryMap(name = "otherland-20261223.pmtiles", bytes = 5, sha256 = "0".repeat(64), title = "Otherland")
            File(maps, map.name).writeBytes(content)
            File(maps, "${other.name}.part").writeBytes(ByteArray(3))
            File(maps, "earlier-20250101.pmtiles").writeBytes(ByteArray(1))
            File(maps, "earlier-20250101.pmtiles.part").writeBytes(ByteArray(1))
            File(maps, "notes").mkdirs()
            File(maps, "notes/inside").writeText("x")
            val store = store(folder, maps = listOf(map, other))
            assertEquals(setOf(map.name, "${other.name}.part"), maps.list().orEmpty().toSet())
            assertEquals(CountryMapStore.State.Ready, store.state(map))
            assertEquals(CountryMapStore.State.Failed(CountryMapStore.stoppedMessage), store.state(other))
            assertEquals(listOf(store.file(map)), store.readyFiles)
            assertTrue(requests.isEmpty())
        }
    }

    /** The row under each country, in iOS's words, in whole percents. */
    @Test
    fun eachRowSaysWhatIosSays() {
        val dates = object : DateLabels {
            override fun day(millisSince1970: Long) = "day $millisSince1970"

            override fun dayAndTime(millisSince1970: Long) = "time $millisSince1970"
        }
        assertEquals("270 MB", countryDetail(CountryMapStore.State.Absent, "270 MB", dates))
        for (percent in 0..100) {
            val state = CountryMapStore.State.Downloading(percent / 100.0)
            assertEquals("270 MB, $percent % downloaded", countryDetail(state, "270 MB", dates))
        }
        assertEquals("270 MB, 33 % downloaded", countryDetail(CountryMapStore.State.Downloading(1.0 / 3), "270 MB", dates))
        assertEquals("270 MB, downloaded", countryDetail(CountryMapStore.State.Ready, "270 MB", dates))
        assertEquals("Try again.", countryDetail(CountryMapStore.State.Failed("Try again."), "270 MB", dates))
        assertEquals(
            "The map server pauses downloads until time 1796000000000.",
            countryDetail(CountryMapStore.State.Paused(Date(startTime)), "270 MB", dates),
        )
    }

    /** The app's list is App/CountryMaps.json itself, which the build copies: no copy is committed. */
    @Test
    fun theListIsTheOneOfTheIosApp() {
        val shared = File(checkNotNull(System.getProperty("speedtrack.sharedAssets")) { "build.gradle.kts names no folder" })
        val list = File("../../App/CountryMaps.json").readBytes()
        assertContentEquals(list, File(shared, "CountryMaps.json").readBytes())
        assertFalse(File("src/main/assets/CountryMaps.json").exists())
        assertTrue(CountryMap.all(list).isNotEmpty())
    }
}

private fun HttpExchange.send(status: Int, body: ByteArray = ByteArray(0), headers: Map<String, String> = emptyMap()) {
    for ((name, value) in headers) responseHeaders.add(name, value)
    sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
    if (body.isNotEmpty()) responseBody.write(body)
}

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
