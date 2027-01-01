package com.aynstars.companion

import android.content.Context
import android.os.StatFs
import android.util.Log
import `in`.dragonbra.javasteam.depotdownloader.DepotConfigStore
import `in`.dragonbra.javasteam.depotdownloader.DepotDownloader
import `in`.dragonbra.javasteam.depotdownloader.IDownloadListener
import `in`.dragonbra.javasteam.depotdownloader.data.AppItem
import `in`.dragonbra.javasteam.depotdownloader.data.DownloadItem
import `in`.dragonbra.javasteam.enums.EDepotFileFlag
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.discovery.ServerQuality
import `in`.dragonbra.javasteam.steam.handlers.steamapps.License
import `in`.dragonbra.javasteam.steam.handlers.steamapps.PICSRequest
import `in`.dragonbra.javasteam.steam.handlers.steamapps.SteamApps
import `in`.dragonbra.javasteam.steam.handlers.steamapps.callback.LicenseListCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import `in`.dragonbra.javasteam.types.DepotManifest
import `in`.dragonbra.javasteam.types.KeyValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-app download and update of a [Game] from Steam (PLAN, in-app game download).
 * Ported from Omori Dual Space's GameDownload.kt, with its own Steam session (login id "ASDL", so
 * it never kicks the achievement / cloud ("ASAT") or presence ("ASAP") sessions).
 *
 * - What: the game's Windows depot, picked from Steam's app info each session (the one with a
 *   public manifest and windows in its os list). The whole depot: www/ plus the NW.js runtime we
 *   don't use, kept so resume and update stay plain.
 * - Where: [downloadDir] in shared storage, so www/ lands at [Game.copyTarget], where the app
 *   already looks, and saves in www/save survive an uninstall. Needs All files access.
 * - Pause = close the downloader; resume = run it again: it checks files already on disk and
 *   fetches only missing or changed chunks. That's also how a copied game is checked and updated:
 *   files the manifest doesn't list (saves, mods/, our own files) are never touched.
 * - File check afterwards: every file of the saved manifest, size + SHA-1. Passed →
 *   `asat-install.json` in the folder (manifest gid). That file is what "installed" means.
 * - Until that check passes, `asat-unfinished` marks the folder: its files may be incomplete or a
 *   mix of two versions, so the ready screen offers RESUME instead of PLAY.
 * - Update check: [checkLatest] reads the public manifest gid from an anonymous session (Steam
 *   gives app info without an account; found in Omori Dual Space), compared with the install file.
 * - No key step: neither game's files are encrypted.
 * - One instance per game ([of]), one run at a time: the login id and the downloader's config
 *   store are shared.
 */
class GameDownload private constructor(val game: Game) {
    private val appId = game.appId
    /** Holds www/ ([Game.copyTarget]), the depot's root. */
    val downloadDir: File = game.dir

    /** Notices when nothing has called [alive] for [limitMs]. */
    internal class StallWatch(private val limitMs: Long, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
        @Volatile private var last = now()
        fun alive() { last = now() }
        val stalled get() = now() - last >= limitMs
    }

    enum class Phase { Waiting, Downloading, Checking, Paused, Failed, Installed }

    data class State(
        val phase: Phase? = null,
        val percent: Float = 0f,
        /** Compressed bytes per second, over the last few seconds. */
        val speed: Long = 0L,
        val message: String? = null,
        val dir: String? = null,
        /** Manifest gid of the checked install in [dir], 0 = none. */
        val installedGid: Long = 0L,
        /** Steam's current public manifest gid and sizes (0 = not read yet). */
        val latestGid: Long = 0L,
        val installBytes: Long = 0L,
        val downloadBytes: Long = 0L,
        /** Whether the last run was over files already there (check / update) rather than a fresh download. */
        val updating: Boolean = false,
        /** A run over [dir] was started and its file check hasn't passed: not ready to play. */
        val unfinished: Boolean = false,
    ) {
        val running get() = phase == Phase.Waiting || phase == Phase.Downloading || phase == Phase.Checking
        val updateAvailable get() = installedGid != 0L && latestGid != 0L && installedGid != latestGid
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    @Volatile private var pauseRequested = false
    /** Counts start() calls: a watcher of an older run (Pause, then Resume quickly) leaves the new one alone. */
    @Volatile private var generation = 0
    @Volatile private var depotId = 0
    @Volatile private var latestAt = 0L

    /** Reads [dir]'s install record (no Steam). Call when the folder is chosen or the app opens. */
    fun scan(dir: File = downloadDir) {
        if (_state.value.running) return
        val gid = readInstalledGid(dir)
        val unfinished = gid == 0L && File(dir, UNFINISHED_FILE).isFile
        // Files from an earlier, unfinished download (the downloader's own folder): show Resume.
        val partial = unfinished || (gid == 0L && File(dir, DepotDownloader.CONFIG_DIR).isDirectory && !File(dir, "www/index.html").isFile)
        _state.update { it.copy(dir = dir.path, installedGid = gid, unfinished = unfinished, phase = when {
            // An update that failed before it touched the files: keep the reason on screen.
            it.phase == Phase.Failed && it.dir == dir.path -> it.phase
            gid != 0L -> Phase.Installed
            it.phase == Phase.Paused || it.phase == Phase.Failed -> it.phase
            partial -> Phase.Paused
            else -> null
        }) }
    }

    /** True when [dir] holds a game this app downloaded (or checked) and the file check passed. */
    fun installed(dir: File = downloadDir) = readInstalledGid(dir) != 0L

    /** Start (or resume, check, or update) the download into [dir]. Returns a message when it can't start. */
    fun start(dir: File = downloadDir): String? = synchronized(Companion) {
        byGame.values.firstOrNull { it !== this && it._state.value.running }?.let {
            return "${it.game.title} is downloading. Pause it or let it finish first."
        }
        if (_state.value.running) return if (_state.value.dir == dir.path) null else "A download is already running."
        if (SteamAccount.blocked("download")) return "Offline test: no Steam."
        val login = SteamAccount.login() ?: return "Sign in with Steam first."
        val known = _state.value.installBytes.takeIf { it > 0 } ?: game.guessBytes
        val have = if (dir.isDirectory) dir.walkTopDown().onEnter { it.name != "mods" && it.name != "save" }.filter { it.isFile }.sumOf { it.length() } else 0L
        val need = (known - have).coerceAtLeast(0L) * 21 / 20
        if (freeBytes(dir) < need) return "Not enough free space: ${need / 1_048_576} MB needed."
        pauseRequested = false
        val gen = ++generation
        val updating = File(dir, "www/index.html").isFile
        _state.update { it.copy(phase = Phase.Waiting, dir = dir.path, speed = 0L, updating = updating, message = "Connecting to Steam…") }
        active = this
        val before = runner
        runner = Thread({
            before?.join(30_000L)
            if (before?.isAlive == true) set(gen, Phase.Failed, "The last download is still stopping. Try again in a minute.")
            else session(dir, login, gen)
        }, "asat-download").apply { isDaemon = true; start() }
        // Keeps it going with the app in the background (notification, wake + Wi-Fi lock).
        DownloadService.start(app)
        return null
    }

    fun pause() {
        val s = _state.value
        if (s.phase == Phase.Waiting || s.phase == Phase.Downloading) {
            pauseRequested = true
            _state.update { it.copy(message = "Pausing…") }
        }
    }

    private fun set(gen: Int, phase: Phase, message: String? = null, percent: Float? = null) {
        if (gen != generation) return
        _state.update { it.copy(phase = phase, message = message, percent = percent ?: it.percent, speed = 0L) }
    }

    // ---- one Steam session: sign in, licenses, app info, download ----

    private fun session(dir: File, login: Pair<String, String>, gen: Int) {
        val config = steamConfig()
        val client = SteamClient(config)
        val manager = CallbackManager(client)
        val user = client.getHandler(SteamUser::class.java)!!
        var done = false
        var retries = 0
        var retrying = false
        var loggedOn = false
        var worker: Thread? = null

        manager.subscribe(ConnectedCallback::class.java) {
            user.logOn(LogOnDetails(username = login.first, accessToken = login.second, shouldRememberPassword = true, loginID = LOGIN_ID))
        }
        manager.subscribe(LoggedOnCallback::class.java) { cb ->
            if (cb.result != EResult.OK) {
                // Busy login server: mark it bad, reconnect to the next (as SteamAccount does).
                if (cb.result in RETRY_LATER && retries < 2) {
                    client.currentEndpoint?.let { client.servers.tryMark(it, config.protocolTypes, ServerQuality.BAD) }
                    retries++
                    retrying = true
                    _state.update { it.copy(message = "Steam was busy, trying another server…") }
                    client.disconnect()
                    return@subscribe
                }
                set(gen, Phase.Failed, "Steam refused the sign-in: ${cb.result}")
                client.disconnect()
                return@subscribe
            }
            loggedOn = true
            _state.update { it.copy(message = "Signed in. Waiting for your licenses…") }
        }
        manager.subscribe(LicenseListCallback::class.java) { cb ->
            if (cb.result != EResult.OK) {
                set(gen, Phase.Failed, "Steam didn't send the license list (${cb.result}).")
                client.disconnect()
                return@subscribe
            }
            val licenses = cb.licenseList
            // App info and the download block: off the callback thread.
            worker = Thread({
                try { work(dir, client, licenses, gen) }
                catch (e: Exception) { Log.e(TAG, "download failed", e); set(gen, Phase.Failed, failText(e)) }
                finally { runCatching { user.logOff() }; client.disconnect() }
            }, "asat-download-work").apply { isDaemon = true; start() }
        }
        manager.subscribe(DisconnectedCallback::class.java) {
            if (retrying && !pauseRequested) {
                retrying = false
                Thread.sleep(1500L * retries)
                client.connect()
            } else {
                if (!loggedOn && _state.value.phase == Phase.Waiting) {
                    set(gen, if (pauseRequested) Phase.Paused else Phase.Failed, if (pauseRequested) null else "Couldn't reach Steam. Check the Wi-Fi.")
                }
                done = true
            }
        }

        client.connect()
        // 90 s until the work starts; after that the session lasts as long as the download.
        val deadline = System.currentTimeMillis() + 90_000L
        while (!done && (worker != null || System.currentTimeMillis() < deadline)) {
            // Return: nothing after this may start the work, or reconnect once a new run clears pauseRequested.
            if (worker == null && pauseRequested) { client.disconnect(); set(gen, Phase.Paused); return }
            manager.runWaitCallbacks(1000L)
        }
        if (!done) {
            client.disconnect()
            if (_state.value.phase == Phase.Waiting) set(gen, Phase.Failed, "Steam didn't answer in time.")
        }
        worker?.join()
        // Steam dropped us mid-download without the work noticing: not stuck on "Downloading".
        if (gen == generation && (_state.value.phase == Phase.Waiting || _state.value.phase == Phase.Downloading)) {
            set(gen, if (pauseRequested) Phase.Paused else Phase.Failed, if (pauseRequested) null else "Steam ended the session. Try again.")
        }
    }

    private fun work(dir: File, client: SteamClient, licensesIn: List<License>, gen: Int) {
        val licenses = if (BuildConfig.DEBUG && debugNoLicenses) emptyList() else licensesIn
        appInfo(client)
        val depot = depotId.takeIf { it != 0 } ?: run { set(gen, Phase.Failed, "Steam's app info named no Windows files for ${game.title}."); return }
        // Without the game on the account the downloader quietly fetches nothing (Omori Dual
        // Space, 2026-12-22): check first and say so plainly.
        _state.update { it.copy(message = "Checking that your account has ${game.title}…") }
        if (!owns(client, licenses)) {
            Log.i(TAG, "account doesn't own the game (${licenses.size} licenses)")
            set(gen, Phase.Failed, "This Steam account doesn't have ${game.title}. Sign in with the account that owns it.")
            return
        }
        if (pauseRequested) { set(gen, Phase.Paused); return }
        dir.mkdirs()
        File(dir, UNFINISHED_FILE).writeText("") // first: a kill in between must not look like a hand-made copy
        File(dir, INSTALL_FILE).delete() // not installed until the file check passes again
        _state.update { it.copy(installedGid = 0L, unfinished = true) }
        val t0 = System.currentTimeMillis()
        var failure: Throwable? = null
        // The chunk callback's percent is 0–1 and its byte counts are running totals. Speed =
        // growth of the total over about 3 s. Callbacks come from several threads, so a total can
        // arrive out of order: keep the max.
        var pct = 0f
        var bytes = 0L
        val window = ArrayDeque<Pair<Long, Long>>()
        var lastUi = 0L
        set(gen, Phase.Downloading, "Starting…", 0f)
        // VZipUtil keeps an 8 MB buffer per worker thread: AsatApp caps the IO pool, plus largeHeap.
        val job = Job()
        val dd = DepotDownloader(client, licenses, debug = false, maxDownloads = 8, maxDecompress = 8, maxFileWrites = 4, parentJob = job)
        // The downloader only logs a chunk it can't fetch or unpack (server says 401/403, the session
        // is gone when it needs a new token) and then waits for it forever, without telling the listener.
        val watch = StallWatch(STALL_MS)
        var stalled = false
        var paused = false
        dd.addListener(object : IDownloadListener {
            override fun onStatusUpdate(message: String) { watch.alive(); Log.d(TAG, message) }
            override fun onFileCompleted(depotId: Int, fileName: String, depotPercentComplete: Float) { watch.alive() }
            override fun onDownloadFailed(item: DownloadItem, error: Throwable) { failure = error; Log.e(TAG, "failed", error) }
            override fun onChunkCompleted(depotId: Int, depotPercentComplete: Float, compressedBytes: Long, uncompressedBytes: Long) {
                watch.alive()
                val now = System.currentTimeMillis()
                val p: Float
                val speed: Long
                synchronized(window) {
                    pct = maxOf(pct, depotPercentComplete * 100f)
                    bytes = maxOf(bytes, compressedBytes)
                    window.addLast(now to bytes)
                    while (window.size > 1 && now - window.first().first > 3000) window.removeFirst()
                    if (now - lastUi < 250) return
                    lastUi = now
                    p = pct
                    val dt = window.last().first - window.first().first
                    speed = if (dt < 500) 0L else (window.last().second - window.first().second) * 1000 / dt
                }
                if (!pauseRequested && gen == generation) _state.update { it.copy(phase = Phase.Downloading, percent = p, speed = speed, message = null) }
            }
            override fun onDepotCompleted(depotId: Int, compressedBytes: Long, uncompressedBytes: Long) {
                Log.i(TAG, "depot $depotId done: ${compressedBytes / 1_048_576} MiB downloaded, ${uncompressedBytes / 1_048_576} MiB on disk, ${(System.currentTimeMillis() - t0) / 1000} s")
            }
        })
        try {
            dd.add(AppItem(appId, installDirectory = dir.absolutePath, depot = listOf(depot)))
            dd.finishAdding()
            val completion = dd.getCompletion()
            while (true) {
                if (pauseRequested) {
                    Log.i(TAG, "paused after ${(System.currentTimeMillis() - t0) / 1000} s, ${bytes / 1_048_576} MiB")
                    paused = true
                    break
                }
                if (gen != generation) return
                if (watch.stalled) { stalled = true; break }
                // A failed file doesn't end the downloader's job: stop waiting, or the screen
                // shows "Downloading… 0 %" forever (seen on the Thor, 2026-12-26).
                if (failure != null) break
                try { completion.get(500, TimeUnit.MILLISECONDS); break } catch (_: TimeoutException) {}
            }
        } catch (e: Exception) {
            failure = failure ?: e
        } finally {
            runCatching { dd.close() }
            // close() only asks it to stop: wait until it has, so nothing writes after this.
            job.cancel()
            runBlocking { withTimeoutOrNull(10_000L) { job.join() } } ?: Log.w(TAG, "the downloader is slow to stop")
        }
        if (paused) { set(gen, Phase.Paused); return }
        if (stalled) {
            Log.w(TAG, "stalled at ${bytes / 1_048_576} MiB, Steam connected: ${client.isConnected}")
            set(gen, Phase.Failed, "Nothing came in from Steam for ${STALL_MS / 60_000} minutes. Check the Wi-Fi and try again.")
            return
        }
        failure?.let { set(gen, Phase.Failed, failText(it)); return }
        set(gen, Phase.Checking, "Checking files…", 0f)
        val gid = verify(dir, depot, gen) ?: return
        File(dir, UNFINISHED_FILE).delete()
        _state.update { it.copy(phase = Phase.Installed, installedGid = gid, unfinished = false, latestGid = if (it.latestGid == 0L) gid else it.latestGid, percent = 100f, message = null) }
        Log.i(TAG, "installed in ${dir.path}: depot $depot, manifest $gid, ${(System.currentTimeMillis() - t0) / 1000} s")
    }

    /**
     * Steam's newest public manifest, from an anonymous session (no account needed), at most once
     * every [everyMs] (a failed check doesn't count). Blocks (call off the main thread). Fills
     * latestGid / sizes; quiet on failure.
     */
    fun checkLatest(everyMs: Long = 30 * 60_000L) {
        if (_state.value.running || System.currentTimeMillis() - latestAt < everyMs) return
        if (SteamAccount.blocked("update check")) return
        latestAt = System.currentTimeMillis()
        val client = SteamClient(steamConfig())
        val manager = CallbackManager(client)
        val user = client.getHandler(SteamUser::class.java)!!
        var done = false
        val read = AtomicBoolean(false)
        manager.subscribe(ConnectedCallback::class.java) { user.logOnAnonymous() }
        manager.subscribe(LoggedOnCallback::class.java) { cb ->
            if (cb.result != EResult.OK) { Log.w(TAG, "latest: anonymous sign-in ${cb.result}"); client.disconnect(); return@subscribe }
            Thread({
                runCatching { read.set(appInfo(client)) }.onFailure { Log.w(TAG, "latest: ${it.message}") }
                runCatching { user.logOff() }
                client.disconnect()
            }, "asat-latest").apply { isDaemon = true; start() }
        }
        manager.subscribe(DisconnectedCallback::class.java) { done = true }
        client.connect()
        val deadline = System.currentTimeMillis() + 45_000L
        while (!done && System.currentTimeMillis() < deadline) manager.runWaitCallbacks(1000L)
        if (!done) client.disconnect()
        if (!read.get()) latestAt = 0L
    }

    /**
     * Whether one of the account's licenses (packages) contains the game: PICS package info lists
     * each package's app ids. Batches of 400, stops when found.
     */
    private fun owns(client: SteamClient, licenses: List<License>): Boolean {
        val apps = client.getHandler(SteamApps::class.java)!!
        for (batch in licenses.map { PICSRequest(it.packageID, it.accessToken) }.chunked(400)) {
            val res = apps.picsGetProductInfo(emptyList(), batch).toFuture().get(60, TimeUnit.SECONDS)
            if (res.results.any { cb -> cb.packages.values.any { p -> p.keyValues["appids"].children.any { it.asInteger() == appId } } }) return true
        }
        return false
    }

    /** One depot from the app info, with its public manifest. */
    internal data class Depot(val id: Int, val os: String, val lang: String, val gid: Long, val size: Long, val download: Long)

    /**
     * The game's app info: which depot holds the Windows files (a public manifest, windows or no
     * os list, English or no language), its newest manifest gid and sizes, into the state. False
     * when Steam's answer had none.
     */
    private fun appInfo(client: SteamClient): Boolean {
        val apps = client.getHandler(SteamApps::class.java)!!
        val res = apps.picsGetProductInfo(listOf(PICSRequest(appId)), emptyList()).toFuture().get(60, TimeUnit.SECONDS)
        val info = res.results.flatMap { it.apps.values }.firstOrNull { it.id == appId } ?: run { Log.w(TAG, "no app info"); return false }
        val depots = depotsFrom(info.keyValues)
        Log.i(TAG, "app info: change ${info.changeNumber}, depots " + depots.joinToString { "${it.id} os=${it.os.ifEmpty { "-" }} lang=${it.lang.ifEmpty { "-" }} gid=${it.gid} size=${it.size}" })
        val pick = pickDepot(depots) ?: run { Log.w(TAG, "no Windows depot with a public manifest"); return false }
        depotId = pick.id
        _state.update { it.copy(latestGid = pick.gid, installBytes = pick.size.takeIf { s -> s > 0 } ?: it.installBytes,
            downloadBytes = pick.download.takeIf { s -> s > 0 } ?: it.downloadBytes) }
        return true
    }

    /** Every file of the depot's installed manifest: exists, right size, SHA-1 matches. Returns the gid. */
    private fun verify(dir: File, depot: Int, gen: Int): Long? {
        val cfg = File(dir, DepotDownloader.CONFIG_DIR)
        val mf = manifestFile(cfg, depot, runCatching { DepotConfigStore.getInstance().installedManifestIDs[depot] }.getOrNull())
            ?: run { set(gen, Phase.Failed, "Steam sent no files for ${game.title}. Try again in a minute."); return null }
        val manifest = DepotManifest.loadFromFile(mf.path) ?: run { set(gen, Phase.Failed, "Couldn't read ${mf.name}."); return null }
        // Symlinks have no content to hash (and shared storage can't hold them): not checked.
        val files = manifest.files.filter { !it.flags.contains(EDepotFileFlag.Directory) && !it.flags.contains(EDepotFileFlag.Symlink) }
        val total = files.sumOf { it.totalSize }.coerceAtLeast(1)
        var doneBytes = 0L
        var bad = 0
        val buf = ByteArray(1 shl 16)
        var lastUi = 0L
        for (f in files) {
            if (gen != generation) return null
            val file = File(dir, f.fileName.replace('\\', '/'))
            doneBytes += f.totalSize
            if (!file.isFile || file.length() != f.totalSize) { bad++; Log.w(TAG, "missing or wrong size: ${f.fileName}"); continue }
            if (f.totalSize == 0L) continue // empty: the size is all there is to check
            val md = MessageDigest.getInstance("SHA-1")
            file.inputStream().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
            if (!md.digest().contentEquals(f.fileHash)) { bad++; Log.w(TAG, "hash mismatch: ${f.fileName}") }
            val now = System.currentTimeMillis()
            if (now - lastUi > 200) { lastUi = now; set(gen, Phase.Checking, "Checking files…", doneBytes * 100f / total) }
        }
        Log.i(TAG, "file check: ${files.size - bad} OK, $bad wrong (manifest ${manifest.manifestGID})")
        if (bad > 0) { set(gen, Phase.Failed, "$bad files didn't match Steam's list. Press again to repair."); return null }
        if (!File(dir, "www/index.html").isFile) { set(gen, Phase.Failed, "Steam's files have no www folder at the top. Report this, please."); return null }
        File(dir, INSTALL_FILE).writeText(JSONObject()
            .put("gid", manifest.manifestGID.toString()).put("depot", depot).put("bytes", total).put("at", System.currentTimeMillis()).toString())
        return manifest.manifestGID
    }

    companion object {
        private const val TAG = "ASAT-download"
        private const val INSTALL_FILE = "asat-install.json"
        /** In the folder from a run's first write until its file check passes. */
        internal const val UNFINISHED_FILE = "asat-unfinished"
        private const val LOGIN_ID = 0x4153444C // "ASDL"
        private val RETRY_LATER = setOf(EResult.ServiceUnavailable, EResult.TryAnotherCM, EResult.Busy, EResult.Timeout)
        /** No sign of life from the downloader for this long = it hangs (or the Wi-Fi is gone). */
        private const val STALL_MS = 3 * 60_000L

        private lateinit var app: Context
        /** The last run's thread, of either game: the next run waits for it, so two never write at once. */
        private var runner: Thread? = null

        private val byGame = Game.values().associateWith { GameDownload(it) }
        fun of(game: Game): GameDownload = byGame.getValue(game)
        /** The picked game's. */
        val current: GameDownload get() = of(Game.current)
        /** The one that runs, or ran last (the notification's). */
        @Volatile var active: GameDownload = of(Game.ISAT)
            private set

        fun init(context: Context) {
            if (::app.isInitialized) return
            app = context.applicationContext
        }

        private fun readInstalledGid(dir: File): Long = runCatching {
            JSONObject(File(dir, INSTALL_FILE).readText()).getString("gid").toLong()
        }.getOrDefault(0L)

        /** Debug builds only (tests over adb): pretend the account has no licenses / the disk is full. */
        @Volatile var debugNoLicenses = false
        @Volatile var debugFreeBytes = -1L

        fun freeBytes(dir: File): Long = if (BuildConfig.DEBUG && debugFreeBytes >= 0) debugFreeBytes else runCatching {
            var d: File? = dir
            while (d != null && !d.exists()) d = d.parentFile
            StatFs((d ?: dir).path).availableBytes
        }.getOrDefault(Long.MAX_VALUE)

        /** JavaSteam cancels every open request when the connection drops: say that, not "CancellationException". */
        internal fun failText(e: Throwable): String =
            if (generateSequence(e) { it.cause }.take(8).any { it is CancellationException }) "Lost the connection to Steam. Check the Wi-Fi and try again."
            else "Download failed: ${e.message ?: e.javaClass.simpleName}"

        /** Every depot that has a public manifest (app info under "depots", or "appinfo/depots"). */
        internal fun depotsFrom(root: KeyValue): List<Depot> {
            var kv = root
            if (kv["depots"] === KeyValue.INVALID && kv["appinfo"] !== KeyValue.INVALID) kv = kv["appinfo"]
            return kv["depots"].children.mapNotNull { d ->
                val id = d.name?.toIntOrNull() ?: return@mapNotNull null
                val pub = d["manifests"]["public"]
                val gid = (pub["gid"].value ?: pub.value)?.toLongOrNull() ?: return@mapNotNull null
                Depot(id, d["config"]["oslist"].value.orEmpty(), d["config"]["language"].value.orEmpty(), gid,
                    pub["size"].value?.toLongOrNull() ?: 0L, pub["download"].value?.toLongOrNull() ?: 0L)
            }
        }

        /** The depot with the Windows files: windows or no os list, English or no language; windows and no language first. */
        internal fun pickDepot(depots: List<Depot>): Depot? =
            depots.filter { (it.os.isEmpty() || it.os.contains("windows")) && (it.lang.isEmpty() || it.lang == "english") }
                .sortedWith(compareBy({ !it.os.contains("windows") }, { it.lang.isNotEmpty() }))
                .firstOrNull()

        /**
         * The saved manifest to check against: the one the downloader just installed ([gid]), else the
         * newest. Not simply the newest: when Steam goes back to an older version whose manifest is
         * still here, the downloader reuses that file and the newest is the wrong version's.
         */
        internal fun manifestFile(cfg: File, depot: Int, gid: Long?): File? =
            File(cfg, "${depot}_$gid.manifest").takeIf { gid != null && it.isFile }
                ?: cfg.listFiles { f -> f.name.startsWith("${depot}_") && f.name.endsWith(".manifest") }?.maxByOrNull { it.lastModified() }
    }
}
