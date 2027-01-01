// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
// Only for apps with the javasteam-depotdownloader dependency: sync.js leaves it out elsewhere.
package thor.steam

import android.os.StatFs
import `in`.dragonbra.javasteam.depotdownloader.DepotConfigStore
import `in`.dragonbra.javasteam.depotdownloader.DepotDownloader
import `in`.dragonbra.javasteam.depotdownloader.IDownloadListener
import `in`.dragonbra.javasteam.depotdownloader.data.AppItem
import `in`.dragonbra.javasteam.depotdownloader.data.DownloadItem
import `in`.dragonbra.javasteam.enums.EDepotFileFlag
import `in`.dragonbra.javasteam.steam.handlers.steamapps.License
import `in`.dragonbra.javasteam.types.DepotManifest
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

enum class DownloadProblem {
    /** Not enough free space, [DownloadException.count] bytes needed. */
    NO_SPACE,
    /** Steam has no files that fit, or sent no answer about them. */
    NO_DEPOT,
    /** The account doesn't have the game. */
    NOT_OWNED,
    /** Nothing came in for minutes: the Wi-Fi is gone, or Steam stopped sending. */
    STALLED,
    /** The connection to Steam broke. */
    LOST_CONNECTION,
    /** Anything else, see [DownloadException.cause]. */
    FAILED,
    /** Steam sent no list of files to check against. */
    NO_FILE_LIST,
    /** [DownloadException.count] files differ from Steam's list. Downloading again repairs them. */
    BAD_FILES,
}

class DownloadException(val problem: DownloadProblem, val count: Long = 0, cause: Throwable? = null) :
    Exception("Download: $problem" + (if (count != 0L) " ($count)" else "") + (cause?.let { ", ${it.message ?: it.javaClass.simpleName}" } ?: ""), cause)

/** What a passed file check found: the version of each depot, and the size of all files. */
class CheckedFiles(val manifests: Map<Int, Long>, val bytes: Long)

/**
 * A game's folder. "Installed" means that [record] is there, and it is only written after the file check passed. The
 * [busyFile] marks a folder whose files may be incomplete or from two versions.
 */
class SteamInstall(val dir: File, doneFile: String, busyFile: String) {
    private val done = File(dir, doneFile)
    private val busy = File(dir, busyFile)

    /** What [finish] wrote, or null: not installed by us, or not finished. */
    fun record(): JSONObject? = runCatching { JSONObject(done.readText()) }.getOrNull()

    /** A download started here and hasn't passed its check. */
    val unfinished get() = record() == null && (busy.isFile || File(dir, DepotDownloader.CONFIG_DIR).isDirectory)

    /** Before the first write. The mark comes first: being killed in between must not look like a complete game. */
    fun begin() {
        dir.mkdirs()
        busy.writeText("")
        done.delete()
    }

    fun finish(record: JSONObject) {
        writeWhole(done, record.toString().toByteArray())
        busy.delete()
    }

    /** Free space that getting to [installBytes] still takes, with some to spare. Folders named in [skip] aren't the game's. */
    fun bytesNeeded(installBytes: Long, skip: Set<String> = emptySet()): Long {
        val have = if (dir.isDirectory) dir.walkTopDown().onEnter { it == dir || it.name !in skip }.filter { it.isFile }.sumOf { it.length() } else 0L
        return (installBytes - have).coerceAtLeast(0L) * 21 / 20
    }

    fun freeBytes(): Long = runCatching {
        var d: File? = dir
        while (d != null && !d.exists()) d = d.parentFile
        StatFs((d ?: dir).path).availableBytes
    }.getOrDefault(Long.MAX_VALUE)
}

/** Tells when nothing has called [alive] for [limitMs]. */
internal class StallWatch(private val limitMs: Long, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var last = now()
    fun alive() { last = now() }
    val stalled get() = now() - last >= limitMs
}

/**
 * Percent and speed from the downloader's news. That comes from several threads and out of order, as running totals
 * per depot: only the highest counts. [sizes] weighs the depots.
 */
internal class DownloadProgress(private val sizes: Map<Int, Long>, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val part = HashMap<Int, Float>()
    private val bytes = HashMap<Int, Long>()
    private val recent = ArrayDeque<Pair<Long, Long>>()
    private var shownAt: Long? = null

    /** [done] is 0 to 1. Returns percent and compressed bytes per second when it's time to show them. */
    @Synchronized
    fun chunk(depot: Int, done: Float, compressed: Long): Pair<Float, Long>? {
        part[depot] = maxOf(part[depot] ?: 0f, done)
        bytes[depot] = maxOf(bytes[depot] ?: 0L, compressed)
        val t = now()
        recent.addLast(t to bytes.values.sum())
        while (recent.size > 1 && t - recent.first().first > 3000) recent.removeFirst()
        shownAt?.let { if (t - it < 250) return null }
        shownAt = t
        val took = recent.last().first - recent.first().first
        return percent() to if (took < 500) 0L else (recent.last().second - recent.first().second) * 1000 / took
    }

    @Synchronized
    fun depotDone(depot: Int) { part[depot] = 1f }

    private fun percent(): Float {
        val weight = sizes.mapValues { (_, s) -> s.coerceAtLeast(1).toDouble() }
        return (weight.entries.sumOf { (d, w) -> (part[d] ?: 0f) * w } * 100 / weight.values.sum()).toFloat().coerceIn(0f, 100f)
    }
}

/** The downloader itself, apart so the tests can play it. */
internal interface Fetcher {
    interface Listener {
        /** Any sign of life. */
        fun alive()
        fun chunk(depot: Int, done: Float, compressed: Long)
        fun depotDone(depot: Int)
        fun failed(error: Throwable)
    }

    fun start(appId: Int, depots: List<Int>, dir: File, listener: Listener)
    /** Waits up to [ms] for the end. True: it ended. Throws what it failed with. */
    fun ended(ms: Long): Boolean
    /** The version of each depot it just put in the folder. */
    fun manifests(): Map<Int, Long>
    /** Stops it, and waits until it writes nothing any more. */
    fun close()
}

/**
 * Downloads, repairs and updates a game's files from Steam. In a [SteamSession]: [fetch], after checking
 * [SteamLibrary.owned]. Then [check], which needs no session. Keep the order [SteamInstall.begin], [fetch], [check],
 * [SteamInstall.finish].
 *
 * To pause, cancel the session; to go on, download again: files that are already right stay, and only missing or
 * changed parts are fetched. Files that aren't in Steam's list (saves, mods) are never touched.
 *
 * Needs android:largeHeap: every unpacking thread keeps 8 MB, and 256 MB wasn't enough. Apps also need the xz and
 * zstd-jni dependencies, which JavaSteam leaves out.
 */
class SteamDownload internal constructor(
    private val log: (String) -> Unit,
    private val stallMs: Long,
    private val newFetcher: (SteamScope, List<License>, (String) -> Unit) -> Fetcher,
) {
    constructor(log: (String) -> Unit = {}) : this(log, 3 * 60_000L, { s, l, lg -> DepotFetcher(s, l, lg) })

    /**
     * Gets [depots] of [appId] into [dir] and returns their versions, for [check]. [onProgress] gets percent and
     * compressed bytes per second, on the downloader's threads. Goes on when only the session with Steam ends: the
     * files come from other servers.
     */
    fun fetch(steam: SteamScope, licenses: List<License>, appId: Int, depots: List<SteamDepot>, dir: File, onProgress: (Float, Long) -> Unit): Map<Int, Long> =
        synchronized(ONE_AT_A_TIME) { // the downloader keeps its records in one place for the whole app
            if (depots.isEmpty()) throw DownloadException(DownloadProblem.NO_DEPOT)
            if (steam.cancelled) throw SteamException(SteamProblem.CANCELLED)
            // The downloader only logs a part that it can't get (the server says no, or a new key is needed while
            // the session is gone), and then waits for it forever.
            val watch = StallWatch(stallMs)
            val progress = DownloadProgress(depots.associate { it.id to it.size })
            val failure = java.util.concurrent.atomic.AtomicReference<Throwable>()
            val fetcher = newFetcher(steam, licenses, log)
            try {
                fetcher.start(appId, depots.map { it.id }, dir, object : Fetcher.Listener {
                    override fun alive() = watch.alive()
                    override fun chunk(depot: Int, done: Float, compressed: Long) {
                        watch.alive()
                        progress.chunk(depot, done, compressed)?.let { (percent, speed) -> if (!steam.cancelled) onProgress(percent, speed) }
                    }
                    override fun depotDone(depot: Int) { watch.alive(); progress.depotDone(depot) }
                    override fun failed(error: Throwable) { failure.compareAndSet(null, error) }
                })
                while (true) {
                    if (steam.cancelled) throw SteamException(SteamProblem.CANCELLED)
                    failure.get()?.let { throw it } // a file that failed doesn't end the downloader
                    if (watch.stalled) throw DownloadException(DownloadProblem.STALLED)
                    if (fetcher.ended(500)) break
                }
                failure.get()?.let { throw it }
                fetcher.manifests()
            } catch (e: Throwable) {
                throw when {
                    e is SteamException || e is DownloadException -> e
                    // JavaSteam cancels every open question when the connection drops.
                    generateSequence(e) { it.cause }.take(8).any { it is CancellationException } -> DownloadException(DownloadProblem.LOST_CONNECTION, cause = e)
                    else -> DownloadException(DownloadProblem.FAILED, cause = e)
                }
            } finally {
                runCatching { fetcher.close() }
            }
        }

    /**
     * Compares every file in [dir] with Steam's list: size and checksum. [versions] is what [fetch] returned. Throws
     * NO_FILE_LIST or BAD_FILES. [onProgress] gets percent.
     */
    fun check(dir: File, depots: List<SteamDepot>, versions: Map<Int, Long>, onProgress: (Float) -> Unit = {}): CheckedFiles {
        val lists = depots.associate { d ->
            d.id to (manifestFile(File(dir, DepotDownloader.CONFIG_DIR), d.id, versions[d.id])?.let { DepotManifest.loadFromFile(it.path) }
                ?: throw DownloadException(DownloadProblem.NO_FILE_LIST))
        }
        // Links have no content to check, and shared storage can't hold them.
        val files = lists.values.flatMap { m ->
            m.files.filter { EDepotFileFlag.Directory !in it.flags && EDepotFileFlag.Symlink !in it.flags }
                .map { WantedFile(it.fileName.replace('\\', '/'), it.totalSize, it.fileHash) }
        }
        val bad = badFiles(dir, files, onProgress)
        log("file check: ${files.size - bad} OK, $bad wrong, versions ${lists.mapValues { it.value.manifestGID }}")
        if (bad > 0) throw DownloadException(DownloadProblem.BAD_FILES, bad.toLong())
        return CheckedFiles(lists.mapValues { it.value.manifestGID }, files.sumOf { it.size })
    }

    internal class WantedFile(val name: String, val size: Long, val sha1: ByteArray)

    internal fun badFiles(dir: File, files: List<WantedFile>, onProgress: (Float) -> Unit): Int {
        val total = files.sumOf { it.size }.coerceAtLeast(1)
        var seen = 0L
        var bad = 0
        var shownAt = System.nanoTime()
        val buf = ByteArray(1 shl 16)
        for (f in files) {
            val file = File(dir, f.name)
            seen += f.size
            if (!file.isFile || file.length() != f.size) { bad++; log("missing or wrong size: ${f.name}"); continue }
            if (f.size > 0) { // empty: the size is all there is
                val md = MessageDigest.getInstance("SHA-1")
                file.inputStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
                if (!md.digest().contentEquals(f.sha1)) { bad++; log("wrong content: ${f.name}") }
            }
            if (System.nanoTime() - shownAt > 200_000_000) { shownAt = System.nanoTime(); onProgress(seen * 100f / total) }
        }
        return bad
    }

    internal companion object {
        private val ONE_AT_A_TIME = Any()

        /**
         * Steam's list for [depot]: of version [gid], else the newest here. Not simply the newest: when Steam goes back
         * to an older version whose list is still here, the newest is the wrong one.
         */
        fun manifestFile(folder: File, depot: Int, gid: Long?): File? =
            File(folder, "${depot}_$gid.manifest").takeIf { gid != null && it.isFile }
                ?: folder.listFiles { f -> f.name.startsWith("${depot}_") && f.name.endsWith(".manifest") }?.maxByOrNull { it.lastModified() }
    }
}

private class DepotFetcher(steam: SteamScope, licenses: List<License>, private val log: (String) -> Unit) : Fetcher {
    private val job = Job()
    // 8 unpackers: unpacking takes the most time.
    private val dd = DepotDownloader(steam.client, licenses, debug = false, maxDownloads = 8, maxDecompress = 8, maxFileWrites = 4, parentJob = job)
    private var depots = emptyList<Int>()

    override fun start(appId: Int, depots: List<Int>, dir: File, listener: Fetcher.Listener) {
        this.depots = depots
        dd.addListener(object : IDownloadListener {
            override fun onStatusUpdate(message: String) = listener.alive()
            override fun onFileCompleted(depotId: Int, fileName: String, depotPercentComplete: Float) = listener.alive()
            override fun onChunkCompleted(depotId: Int, depotPercentComplete: Float, compressedBytes: Long, uncompressedBytes: Long) =
                listener.chunk(depotId, depotPercentComplete, compressedBytes)
            override fun onDepotCompleted(depotId: Int, compressedBytes: Long, uncompressedBytes: Long) {
                log("depot $depotId done: ${compressedBytes / 1_048_576} MB downloaded, ${uncompressedBytes / 1_048_576} MB on disk")
                listener.depotDone(depotId)
            }
            override fun onDownloadFailed(item: DownloadItem, error: Throwable) = listener.failed(error)
        })
        dd.add(AppItem(appId, installDirectory = dir.absolutePath, depot = depots))
        dd.finishAdding()
    }

    override fun ended(ms: Long) = try { dd.getCompletion().get(ms, TimeUnit.MILLISECONDS); true } catch (_: TimeoutException) { false }

    override fun manifests(): Map<Int, Long> = runCatching {
        val all = DepotConfigStore.getInstance().installedManifestIDs
        depots.mapNotNull { d -> all[d]?.let { d to it } }.toMap()
    }.getOrDefault(emptyMap())

    override fun close() {
        dd.close()
        job.cancel() // close() only asks it to stop
        runBlocking { withTimeoutOrNull(10_000L) { job.join() } } ?: log("the downloader is slow to stop")
    }
}
