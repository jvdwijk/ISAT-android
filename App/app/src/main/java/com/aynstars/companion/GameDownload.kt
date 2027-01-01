package com.aynstars.companion

import android.content.Context
import android.util.Log
import `in`.dragonbra.javasteam.depotdownloader.DepotDownloader
import `in`.dragonbra.javasteam.types.KeyValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import thor.steam.DownloadException
import thor.steam.DownloadProblem
import thor.steam.SteamCancel
import thor.steam.SteamDepot
import thor.steam.SteamDownload
import thor.steam.SteamException
import thor.steam.SteamInstall
import thor.steam.SteamLibrary
import thor.steam.SteamLicenses
import thor.steam.SteamProblem
import thor.steam.SteamScope
import thor.steam.SteamSession
import thor.steam.SteamStep
import java.io.File
import java.util.concurrent.CancellationException

/**
 * In-app download and update of a [Game] from Steam (PLAN, in-app game download). The Steam work is
 * the shared code in thor/steam; here are this app's folders, state and texts.
 *
 * - What: the game's Windows depot, picked from Steam's app info each session. The whole depot:
 *   www/ plus the NW.js runtime we don't use, kept so resume and update stay plain.
 * - Where: [downloadDir] in shared storage, so www/ lands at [Game.copyTarget], where the app
 *   already looks, and saves in www/save survive an uninstall. Needs All files access.
 * - Pause = stop the downloader; resume = run it again: it checks files already on disk and
 *   fetches only missing or changed chunks. That's also how a copied game is checked and updated:
 *   files the manifest doesn't list (saves, mods/, our own files) are never touched.
 * - File check afterwards: every file of the saved manifest, size + SHA-1. Passed →
 *   `asat-install.json` in the folder (manifest gid). That file is what "installed" means.
 * - Until that check passes, `asat-unfinished` marks the folder: its files may be incomplete or a
 *   mix of two versions, so the ready screen offers RESUME instead of PLAY.
 * - Update check: [checkLatest] reads the public manifest gid from an anonymous session, compared
 *   with the install file.
 * - No key step: neither game's files are encrypted.
 * - One instance per game ([of]), one run at a time: the login id and the downloader's config
 *   store are shared.
 */
class GameDownload private constructor(val game: Game) {
    private val appId = game.appId
    /** Holds www/ ([Game.copyTarget]), the depot's root. */
    val downloadDir: File = game.dir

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
    /** The newest run's. An older run that is still stopping (Pause, then Resume quickly) leaves the state alone. */
    @Volatile private var cancel = SteamCancel()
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
        if (!SteamAccount.signedIn) return "Sign in with Steam first."
        val need = install(dir).bytesNeeded(_state.value.installBytes.takeIf { it > 0 } ?: game.guessBytes, NOT_THE_GAMES)
        if (freeBytes(dir) < need) return noSpace(need)
        val mine = SteamCancel()
        cancel = mine
        val updating = File(dir, "www/index.html").isFile
        _state.update { it.copy(phase = Phase.Waiting, dir = dir.path, speed = 0L, updating = updating, message = SteamAccount.CONNECTING) }
        active = this
        val before = runner
        runner = Thread({
            before?.join(30_000L)
            if (before?.isAlive == true) set(mine, Phase.Failed, "The last download is still stopping. Try again in a minute.")
            else download(install(dir), SteamAccount.session(LOGIN_ID), mine)
        }, "asat-download").apply { isDaemon = true; start() }
        // Keeps it going with the app in the background (notification, wake + Wi-Fi lock).
        DownloadService.start(app)
        return null
    }

    fun pause() {
        val s = _state.value
        if (s.phase == Phase.Waiting || s.phase == Phase.Downloading) {
            cancel.cancel()
            _state.update { it.copy(message = "Pausing…") }
        }
    }

    private fun update(mine: SteamCancel, f: (State) -> State) { if (mine === cancel) _state.update(f) }

    private fun set(mine: SteamCancel, phase: Phase, message: String? = null, percent: Float? = null) =
        update(mine) { it.copy(phase = phase, message = message, percent = percent ?: it.percent, speed = 0L) }

    // ---- one run: sign in, licenses, app info, download, file check ----

    private fun download(install: SteamInstall, session: SteamSession, mine: SteamCancel) {
        val began = System.currentTimeMillis()
        try {
            val licenses = SteamLicenses()
            val (depot, versions) = session.run(SteamSession.Scan.NEVER, mine, { show(mine, it) }, licenses::listen) { fetch(it, licenses, install, mine) }
            set(mine, Phase.Checking, "Checking files…", 0f)
            val checked = steamDownload.check(install.dir, listOf(depot), versions) { set(mine, Phase.Checking, "Checking files…", it) }
            if (!File(install.dir, "www/index.html").isFile) {
                set(mine, Phase.Failed, "Steam's files have no www folder at the top. Report this, please.")
                return
            }
            val gid = checked.manifests.getValue(depot.id)
            install.finish(JSONObject().put("gid", gid.toString()).put("depot", depot.id).put("bytes", checked.bytes).put("at", System.currentTimeMillis()))
            update(mine) { it.copy(phase = Phase.Installed, installedGid = gid, unfinished = false, latestGid = if (it.latestGid == 0L) gid else it.latestGid,
                percent = 100f, speed = 0L, message = null) }
            Log.i(TAG, "installed in ${install.dir.path}: depot ${depot.id}, manifest $gid, ${(System.currentTimeMillis() - began) / 1000} s")
        } catch (e: Throwable) {
            val problem = (e as? SteamException)?.problem
            Log.w(TAG, "stopped after ${(System.currentTimeMillis() - began) / 1000} s: ${e.message ?: e.javaClass.simpleName}")
            if (problem == SteamProblem.SIGNED_OUT) SteamAccount.signedOut()
            if (problem == SteamProblem.CANCELLED || (mine.cancelled && e !is DownloadException)) set(mine, Phase.Paused)
            else set(mine, Phase.Failed, failText(e, game.title))
        }
    }

    private fun show(mine: SteamCancel, step: SteamStep) {
        if (mine.cancelled) return // "Pausing…" stays
        update(mine) { it.copy(message = when (step) {
            SteamStep.TryingAnotherServer -> "Steam was busy, trying another server…"
            SteamStep.Working -> "Signed in. Waiting for your licenses…"
            else -> SteamAccount.CONNECTING
        }) }
    }

    private fun fetch(steam: SteamScope, licenses: SteamLicenses, install: SteamInstall, mine: SteamCancel): Pair<SteamDepot, Map<Int, Long>> {
        val all = licenses.get(steam)
        val have = if (BuildConfig.DEBUG && debugNoLicenses) emptyList() else all
        val depot = SteamLibrary.info(steam.client, appId)?.let(::readInfo) ?: throw DownloadException(DownloadProblem.NO_DEPOT)
        // Without the game on the account the downloader quietly fetches nothing (Omori Dual
        // Space, 2026-12-22): check first and say so plainly.
        if (!mine.cancelled) update(mine) { it.copy(message = "Checking that your account has ${game.title}…") }
        if (appId !in SteamLibrary.owned(steam.client, have, setOf(appId))) throw DownloadException(DownloadProblem.NOT_OWNED)
        if (steam.cancelled) throw SteamException(SteamProblem.CANCELLED)
        install.begin() // not installed until the file check passes again
        update(mine) { it.copy(installedGid = 0L, unfinished = true) }
        set(mine, Phase.Downloading, "Starting…", 0f)
        return depot to steamDownload.fetch(steam, have, appId, listOf(depot), install.dir) { percent, speed ->
            if (!mine.cancelled) update(mine) { if (it.phase == Phase.Downloading) it.copy(percent = percent, speed = speed, message = null) else it }
        }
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
        val depot = try {
            SteamSession.anonymous().run { steam -> SteamLibrary.info(steam.client, appId)?.let(::readInfo) }
        } catch (e: Exception) {
            Log.w(TAG, "latest: ${e.message ?: e.javaClass.simpleName}")
            null
        }
        if (depot == null) latestAt = 0L
    }

    /** The depot with the Windows files; its newest version and sizes go into the state. */
    private fun readInfo(info: KeyValue): SteamDepot? {
        val depots = SteamLibrary.depots(info)
        Log.i(TAG, "app info: depots " + depots.joinToString { "${it.id} os=${it.os.ifEmpty { "-" }} lang=${it.lang.ifEmpty { "-" }} gid=${it.gid} size=${it.size}" })
        val pick = SteamLibrary.windowsDepot(depots) ?: return null
        _state.update { it.copy(latestGid = pick.gid, installBytes = pick.size.takeIf { s -> s > 0 } ?: it.installBytes,
            downloadBytes = pick.download.takeIf { s -> s > 0 } ?: it.downloadBytes) }
        return pick
    }

    companion object {
        private const val TAG = "ASAT-download"
        private const val INSTALL_FILE = "asat-install.json"
        /** In the folder from a run's first write until its file check passes. */
        internal const val UNFINISHED_FILE = "asat-unfinished"
        /** Not SteamAccount's or SteamPresence's: the same id would make Steam replace one session with the other. */
        private const val LOGIN_ID = 0x4153444C // "ASDL"
        /** Folders in the game's folder that aren't part of Steam's files. */
        private val NOT_THE_GAMES = setOf("mods", "save")

        private lateinit var app: Context
        /** The last run's thread, of either game: the next run waits for it, so two never write at once. */
        private var runner: Thread? = null
        private val steamDownload = SteamDownload { Log.i(TAG, it) }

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

        private fun install(dir: File) = SteamInstall(dir, INSTALL_FILE, UNFINISHED_FILE)

        private fun readInstalledGid(dir: File): Long = install(dir).record()?.optString("gid")?.toLongOrNull() ?: 0L

        /** Debug builds only (tests over adb): pretend the account has no licenses / the disk is full. */
        @Volatile var debugNoLicenses = false
        @Volatile var debugFreeBytes = -1L

        fun freeBytes(dir: File): Long = if (BuildConfig.DEBUG && debugFreeBytes >= 0) debugFreeBytes else install(dir).freeBytes()

        private fun noSpace(bytes: Long) = "Not enough free space: ${bytes / 1_048_576} MB needed."
        private const val LOST = "Lost the connection to Steam. Check the Wi-Fi and try again."

        /** JavaSteam cancels every open request when the connection drops: say that, not "CancellationException". */
        internal fun failText(e: Throwable, title: String): String {
            val cause = if (e is DownloadException) e.cause else e
            val lost = generateSequence(cause) { it.cause }.take(8).any { it is CancellationException }
            return when {
                e is DownloadException -> when (e.problem) {
                    DownloadProblem.NO_SPACE -> noSpace(e.count)
                    DownloadProblem.NO_DEPOT -> "Steam's app info named no Windows files for $title."
                    DownloadProblem.NOT_OWNED -> "This Steam account doesn't have $title. Sign in with the account that owns it."
                    DownloadProblem.STALLED -> "Nothing came in from Steam for 3 minutes. Check the Wi-Fi and try again."
                    DownloadProblem.LOST_CONNECTION -> LOST
                    DownloadProblem.FAILED -> if (lost) LOST else "Download failed: ${cause?.message ?: cause?.javaClass?.simpleName}"
                    DownloadProblem.NO_FILE_LIST -> "Steam sent no files for $title. Try again in a minute."
                    DownloadProblem.BAD_FILES -> "${e.count} files didn't match Steam's list. Press again to repair."
                }
                e is SteamException -> SteamAccount.text(e) ?: "Cancelled."
                lost -> LOST
                else -> "Download failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }
}
