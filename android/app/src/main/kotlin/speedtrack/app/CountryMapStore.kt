package speedtrack.app

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.min
import speedtrack.logic.CountryMap
import speedtrack.logic.Date

/**
 * The OpenStreetMap files on the phone, as App/CountryMapStore.swift, by Marc's decision of
 * 2026-11-11 for iOS and his "Online + Outlines + OSM" of 2026-12-09 for Android. A tap in Settings
 * downloads one from the map server, maps.1201.de, which learns the phone's address and the
 * country, never the position, and the map uses it only once its size and SHA-256 match
 * CountryMaps.json. What arrives goes straight into a partial file, so a download that breaks off,
 * or a process that Android ends meanwhile, keeps it: the next tap asks the server only for the
 * rest, since the server charges every byte it sends against a budget of 10 GB a day and 100 GB a
 * month. Once that is spent it pauses downloads, and the row says until when and offers no
 * download before then. Nothing downloads by itself, and nothing is tried again but by a tap.
 *
 * The process has one, [shared]. Everything here runs on [main], the main thread, but the
 * downloads: each runs on a thread of its map's, which also checks the file and removes the part of
 * a cancelled one, in turn, so that no two touch a map's files at once. A download runs while the
 * app is on screen or its process otherwise keeps running, with no service: one that Android
 * freezes or ends keeps its part for the next tap.
 */
class CountryMapStore(
    /** The countries of CountryMaps.json, in its order, which Settings lists. */
    val maps: List<CountryMap>,
    /** Maps in the no-backup files directory, outside the phone's backup. */
    private val directory: File,
    /** CountryMap.server, the map server, and in the tests a server of their own on the box. */
    private val server: String,
    private val main: Executor,
    /** Runs a task on the main thread after so many milliseconds. */
    private val later: (Long, Runnable) -> Unit,
    /** Whether Data Saver holds the app's downloads back on the network in use. */
    private val dataSaverOn: () -> Boolean,
    private val now: () -> Date = { Date.now() },
) {
    /** iOS's states of a map. */
    sealed interface State {
        data object Absent : State

        data class Downloading(val fraction: Double) : State

        data object Ready : State

        data class Failed(val message: String) : State

        /** The map server takes no downloads until then. */
        data class Paused(val until: Date) : State
    }

    private var states by mutableStateOf(emptyMap<String, State>())

    /** The files that MapLibre can draw, in the list's order, as iOS's readyFiles. */
    var readyFiles by mutableStateOf(emptyList<File>())
        private set

    /** The download that runs for each map, by name, until it ends or is cancelled. */
    private val downloads = mutableMapOf<String, Download>()
    private val workers = mutableMapOf<String, Executor>()

    init {
        directory.mkdirs()
        removeUnlisted()
        for (map in maps) {
            if (file(map).isFile) {
                set(map, State.Ready)
            } else if (part(map).length() > 0) {
                set(map, State.Failed(stoppedMessage))
            }
        }
    }

    fun state(map: CountryMap): State = states[map.name] ?: State.Absent

    fun download(map: CountryMap) {
        if (state(map) is State.Paused || map.name in downloads) return
        // Data Saver means no large downloads, as Low Data Mode does on iOS.
        if (dataSaverOn()) {
            set(map, State.Failed(dataSaverMessage))
            return
        }
        val download = Download(map, server + map.url.removePrefix(CountryMap.server))
        downloads[map.name] = download
        set(map, State.Downloading(min(part(map).length().toDouble() / map.bytes, 1.0)))
        worker(map).execute(download)
    }

    /** Stops a download and throws away what it has. */
    fun cancel(map: CountryMap) {
        downloads.remove(map.name)?.cancel()
        // On the map's thread, once the download there has ended.
        worker(map).execute { part(map).delete() }
        set(map, State.Absent)
    }

    fun delete(map: CountryMap) {
        cancel(map)
        file(map).delete()
    }

    fun file(map: CountryMap) = File(directory, map.name)

    private fun part(map: CountryMap) = File(directory, map.name + ".part")

    private fun set(map: CountryMap, state: State) {
        states = states + (map.name to state)
        val ready = maps.filter { state(it) == State.Ready }.map(::file)
        if (ready != readyFiles) readyFiles = ready
    }

    private fun progressed(download: Download, fraction: Double) {
        if (downloads[download.map.name] === download) set(download.map, State.Downloading(fraction))
    }

    /** [outcome] is [State.Ready] once the part has passed its check, and only then becomes the map. */
    private fun finished(download: Download, outcome: State) {
        val map = download.map
        // Cancelled meanwhile: a cancel keeps nothing, and the part goes once the download has ended.
        if (downloads[map.name] !== download) return
        downloads.remove(map.name)
        val state = if (outcome == State.Ready) install(map) else outcome
        set(map, state)
        if (state is State.Paused) endPause(map, state)
    }

    private fun install(map: CountryMap): State = try {
        Files.move(part(map).toPath(), file(map).toPath(), StandardCopyOption.REPLACE_EXISTING)
        State.Ready
    } catch (failure: IOException) {
        State.Failed("The map could not be saved: ${failure.describe()}")
    }

    /**
     * Ends [pause] once its time has come, as iOS does. Android's delays count the time since the
     * phone started, which stops while it sleeps, so the clock is read again at least every minute.
     */
    private fun endPause(map: CountryMap, pause: State.Paused) {
        val seconds = pause.until.timeIntervalSince(now()).coerceIn(0.0, 60.0)
        later(
            ceil(seconds * 1_000).toLong(),
            Runnable {
                if (state(map) != pause) return@Runnable
                if (now() < pause.until) endPause(map, pause) else set(map, State.Absent)
            },
        )
    }

    /** Files of earlier lists would only take space. */
    private fun removeUnlisted() {
        val kept = maps.flatMap { listOf(file(it).name, part(it).name) }.toSet()
        for (found in directory.listFiles().orEmpty()) {
            if (found.name !in kept) found.deleteRecursively()
        }
    }

    /** The thread of [map]'s downloads, one at a time, which ends after half a minute without one. */
    private fun worker(map: CountryMap): Executor = workers.getOrPut(map.name) {
        ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
            Thread(task, "Map ${map.name}").apply { isDaemon = true }
        }
    }

    /** One download of [map] from [address], which runs on the map's thread. */
    private inner class Download(val map: CountryMap, private val address: String) : Runnable {
        @Volatile private var cancelled = false

        @Volatile private var connection: HttpURLConnection? = null

        /**
         * Also ends a transfer that waits for the server. Android counts closing a connection as
         * network access, which the main thread must not make.
         */
        fun cancel() {
            cancelled = true
            connection?.let { open -> Thread({ open.disconnect() }, "Map ${map.name}").start() }
        }

        override fun run() {
            val outcome = try {
                if (cancelled) State.Absent else fetch()
            } catch (failure: Exception) {
                // The platform's connection may throw more than IOException, as when a cancel
                // closes it meanwhile, and a thread that stops on one would stop the app.
                if (cancelled) State.Absent else State.Failed("The download failed: ${failure.describe()}")
            }
            main.execute { finished(this, outcome) }
        }

        private fun fetch(): State {
            val part = part(map)
            val offset = part.length()
            val connection = try {
                URI(address).toURL().openConnection() as HttpURLConnection
            } catch (failure: IOException) {
                return State.Failed("The download failed: ${failure.describe()}")
            }
            this.connection = connection
            try {
                // A cancel that came before the connection.
                if (cancelled) return State.Absent
                connection.useCaches = false
                // The map server sends no redirects, and one is not followed: its answer fails
                // CountryMap.answer's check of the status.
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 30_000
                connection.readTimeout = 60_000
                // Android's own would name the phone's model.
                connection.setRequestProperty("User-Agent", "Speedtrack")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                val status = try {
                    connection.responseCode
                } catch (failure: IOException) {
                    return State.Failed("The download failed: ${failure.describe()}")
                }
                val answer = map.answer(
                    status = status,
                    contentRange = connection.getHeaderField("Content-Range"),
                    retryAfter = connection.getHeaderField("Retry-After"),
                    offset = offset,
                    now = now(),
                )
                return when (answer) {
                    CountryMap.Answer.Append -> receive(connection, part, start = offset)
                    CountryMap.Answer.Restart -> receive(connection, part, start = 0)
                    CountryMap.Answer.Complete -> check(part)
                    is CountryMap.Answer.Paused -> State.Paused(answer.until)
                    is CountryMap.Answer.Refused -> {
                        if (answer.discardPart) part.delete()
                        State.Failed(answer.message)
                    }
                }
            } finally {
                connection.disconnect()
            }
        }

        /** Writes the rest of the file to [part], which holds [start] bytes of it, and checks it. */
        private fun receive(connection: HttpURLConnection, part: File, start: Long): State {
            var written = start
            var percent = -1
            val block = ByteArray(1 shl 16)
            try {
                FileOutputStream(part, start > 0).use { output ->
                    val input = try {
                        connection.inputStream
                    } catch (_: IOException) {
                        return State.Failed(stoppedMessage)
                    }
                    while (true) {
                        if (cancelled) return State.Absent
                        val count = try {
                            input.read(block)
                        } catch (_: IOException) {
                            return State.Failed(stoppedMessage)
                        }
                        if (count < 0) break
                        // An answer longer than the file is wrong, and would only fill the phone.
                        if (written + count > map.bytes) {
                            part.delete()
                            return State.Failed(damagedMessage)
                        }
                        output.write(block, 0, count)
                        written += count
                        // Whole percents only, so that the main thread is not called for every few
                        // kilobytes.
                        val reached = (written * 100 / map.bytes).toInt()
                        if (reached != percent) {
                            percent = reached
                            main.execute { progressed(this, reached / 100.0) }
                        }
                    }
                }
            } catch (failure: IOException) {
                // The part could not be opened, written or closed.
                return State.Failed("The map could not be saved: ${failure.describe()}")
            }
            return check(part)
        }

        /** Whether the part is the whole map, by its size and SHA-256, as iOS's finish checks it. */
        private fun check(part: File): State {
            val size = part.length()
            if (size != map.bytes) {
                if (size > map.bytes) {
                    part.delete()
                    return State.Failed(damagedMessage)
                }
                return State.Failed(stoppedMessage)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                FileInputStream(part).use { input ->
                    val block = ByteArray(1 shl 20)
                    while (true) {
                        if (cancelled) return State.Absent
                        val count = input.read(block)
                        if (count < 0) break
                        digest.update(block, 0, count)
                    }
                }
            } catch (failure: IOException) {
                return State.Failed("The map could not be saved: ${failure.describe()}")
            }
            val sha256 = digest.digest().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
            if (sha256 != map.sha256) {
                part.delete()
                return State.Failed(damagedMessage)
            }
            return State.Ready
        }
    }

    companion object {
        const val stoppedMessage = "The download stopped. Download again to continue where it stopped."
        const val damagedMessage = "The download was damaged. Download again."
        const val dataSaverMessage = "Data Saver is on, so the map was not downloaded."

        private var instance: CountryMapStore? = null

        /** The process's one store, for the countries of the app's copy of CountryMaps.json. */
        fun shared(context: Context): CountryMapStore =
            instance ?: create(context.applicationContext).also { instance = it }

        private fun create(context: Context): CountryMapStore {
            val network = context.getSystemService(ConnectivityManager::class.java)
            val handler = Handler(Looper.getMainLooper())
            val list = try {
                context.assets.open("CountryMaps.json").use { it.readBytes() }
            } catch (_: IOException) {
                null
            }
            return CountryMapStore(
                maps = CountryMap.all(list),
                directory = File(context.noBackupFilesDir, "Maps"),
                server = CountryMap.server,
                main = context.mainExecutor,
                later = { delay, task -> handler.postDelayed(task, delay) },
                // Data Saver holds back only metered networks, and the app only while the user has
                // not exempted it.
                dataSaverOn = {
                    network.isActiveNetworkMetered &&
                        network.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
                },
            )
        }
    }
}

/**
 * The line under a country's name in Settings, as iOS's CountryRow writes it, with its [size] as the
 * phone writes a file's. Whole percents, as the download counts them: a fraction such as 0.29 times
 * 100 falls just short of 29 in a Double.
 */
fun countryDetail(state: CountryMapStore.State, size: String, dates: DateLabels): String = when (state) {
    CountryMapStore.State.Absent -> size
    is CountryMapStore.State.Downloading -> "$size, ${(state.fraction * 100 + 1e-9).toInt()} % downloaded"
    CountryMapStore.State.Ready -> "$size, downloaded"
    is CountryMapStore.State.Failed -> state.message
    is CountryMapStore.State.Paused ->
        "The map server pauses downloads until ${dates.dayAndTime(state.until.millisSince1970)}."
}

/** An error's text for the user, or its kind where it has none. */
private fun Exception.describe(): String = localizedMessage ?: javaClass.simpleName
