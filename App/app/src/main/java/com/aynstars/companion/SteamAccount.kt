package com.aynstars.companion

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.base.IPacketMsg
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverLogin.CMsgClientAccountInfo
import `in`.dragonbra.javasteam.steam.handlers.ClientMsgHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import thor.steam.AchievementException
import thor.steam.AchievementProblem
import thor.steam.AchievementSync
import thor.steam.CloudException
import thor.steam.KeystoreKey
import thor.steam.LoginStore
import thor.steam.PrefsSlot
import thor.steam.SteamAchievements
import thor.steam.SteamCancel
import thor.steam.SteamCloudSaves
import thor.steam.SteamException
import thor.steam.SteamProblem
import thor.steam.SteamSession
import thor.steam.SteamStep
import thor.steam.SteamUserStats
import java.io.File
import kotlin.concurrent.thread

/**
 * The app as its own Steam client for In Stars and Time's achievements and cloud saves (PLAN: Steam
 * achievements). Sign in once with a QR code approved in the Steam phone app. [sync] sends only
 * achievements the game itself unlocked in this app (save/nwcompat.json) that aren't on the account
 * yet, then reads back to confirm.
 *
 * Signing in, keeping the login and the messages are the shared code in thor/steam; here are this
 * app's names, state and texts. Keep the names and numbers: with others, players have to sign in again.
 */
object SteamAccount {
    private const val TAG = "ASAT-steam"
    /** Our own login id, so this session can't replace GameNative's Steam on the same device. */
    private const val LOGIN_ID = 0x41534154 // "ASAT"

    data class State(
        /** The login name; null = not signed in. For showing, use [shownName]. */
        val account: String? = null,
        /** The Steam nickname, as Steam last sent it. */
        val nickname: String? = null,
        val onSteam: Set<String> = emptySet(),
        val step: String = "",
        val qrUrl: String? = null,
        val note: String? = null,
        val error: String? = null,
        val running: Boolean = false,
        /** Steam Cloud saves (SaveCloud): on unless turned off on the setup screen. */
        val cloudOn: Boolean = true,
        val cloudNote: String? = null,
        val cloudError: String? = null,
        val cloudAt: Long = 0L,
        /** Saves changed here and on Steam: nothing syncs until the player picks ([pickSaves]). */
        val clash: SaveCloud.Clash? = null,
        /** DECIDE LATER: the question waits behind CHOOSE on STEAM & SAVES. */
        val clashLater: Boolean = false,
        /** Show as in-game on Steam while playing, which also counts play time ([SteamPresence]). */
        val playingOn: Boolean = true,
    ) {
        /** The nickname, or the login name while Steam has not sent one. */
        val shownName get() = nickname?.takeIf { it.isNotBlank() } ?: account
    }

    /**
     * One run's work: achievements to send, and (with [saveDir]) a save sync. [extras] false =
     * only sign in (the prologue has no achievements or cloud saves on Steam).
     */
    private data class Job(val ids: List<String>, val saveDir: File? = null, val full: Boolean = false, val extras: Boolean = true,
        val pick: SaveCloud.Pick? = null)

    /**
     * The save folder Steam Cloud may touch: In Stars and Time's only. The prologue's saves have
     * the same file names, so in this sync they would replace the player's other saves.
     */
    internal fun cloudDir(gameDir: String?): File? =
        gameDir?.takeIf { Game.at(it) == Game.ISAT }?.let { File(it, "save") }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private lateinit var prefs: SharedPreferences
    private lateinit var store: LoginStore
    private lateinit var steam: SteamSession
    private lateinit var achievements: SteamAchievements
    private lateinit var unlockedFile: File
    @Volatile private var cancel = SteamCancel()
    /** The achievements this run is about. */
    @Volatile private var ids = emptyList<String>()
    private var pending: Job? = null

    internal val ready get() = ::achievements.isInitialized

    @Synchronized
    fun init(context: Context) {
        if (ready) return
        val app = context.applicationContext
        val p = app.getSharedPreferences("asat_steam", Context.MODE_PRIVATE)
        prefs = p
        store = LoginStore(PrefsSlot(p), KeystoreKey("asat_steam_login"))
        AchievementList.filesDir = app.filesDir
        AchievementList.assets = app.assets
        _state.value = State(account = store.read()?.account, nickname = p.getString("nickname", null),
            onSteam = p.getStringSet("onSteam", emptySet())!!.toSet(),
            cloudOn = p.getBoolean("cloudOn", true), cloudAt = p.getLong("cloudAt", 0L),
            playingOn = p.getBoolean("playingOn", true))
        unlockedFile = File(app.filesDir, "steam_to_send.json")
        steam = session(LOGIN_ID)
        achievements = SteamAchievements(
            steam, Game.ISAT.appId, unlockedFile, File(app.filesDir, "steam_on_account.txt"),
            File(app.filesDir, "steam_achievements.json"), // read by AchievementList
            log = { Log.i(TAG, it) }, dryRun = { false }, onSignedOut = ::signedOut, onSync = ::synced,
            newStats = { c -> c.addHandler(Nickname()); SteamUserStats(Game.ISAT.appId).also(c::addHandler) },
        )
    }

    /** A session of its own kind, with the same saved login. Whoever starts one asks [blocked] first. */
    internal fun session(loginId: Int) = SteamSession(store, loginId, "Ayn Stars And Time")

    /** Steam sends the nickname after every sign-in, so a changed one shows after the next sync. */
    private class Nickname : ClientMsgHandler() {
        override fun handleMsg(packetMsg: IPacketMsg) {
            if (packetMsg.msgType != EMsg.ClientAccountInfo) return
            val name = ClientMsgProtobuf<CMsgClientAccountInfo.Builder>(CMsgClientAccountInfo::class.java, packetMsg).body.personaName
            if (name.isNullOrBlank() || store.read() == null) return
            prefs.edit().putString("nickname", name).apply()
            _state.update { it.copy(nickname = name) }
        }
    }

    val signedIn get() = _state.value.account != null

    /** QR sign-in, then a sync of [ids] (and of the saves in [gameDir]). */
    fun signIn(ids: List<String>, gameDir: String? = null) =
        launch(qr = true, Job(ids, cloudDir(gameDir), full = true, extras = Game.current.steamExtras))

    /** Silent sign-in with the saved login, then send what's missing. */
    fun sync(ids: List<String>) { if (signedIn) launch(qr = false, Job(ids)) }

    /**
     * Steam Cloud saves. [full] (setup screen, game closed): both ways. Otherwise (leaving the
     * game) upload only, and only when a save changed since the last sync: no Steam session for nothing.
     */
    fun syncSaves(gameDir: String, full: Boolean) {
        if (!signedIn || !_state.value.cloudOn) return
        thread(name = "steam-cloud-check", isDaemon = true) {
            val dir = cloudDir(gameDir) ?: return@thread
            if (!full && !SaveCloud.localChanged(dir, prefs)) return@thread
            launch(qr = false, Job(AchievementList.localAchievements(gameDir), dir, full))
        }
    }

    /**
     * Debug builds: one silent run with achievements and an upload-only cloud pass, even when
     * no save changed (that pass then writes nothing, but every Steam Cloud call runs). For
     * checking a JavaSteam upgrade over adb (debugDownload's `steamTest`).
     */
    internal fun debugSessionCheck(gameDir: String) {
        if (!BuildConfig.DEBUG || !signedIn) return
        launch(qr = false, Job(AchievementList.localAchievements(gameDir), cloudDir(gameDir)?.takeIf { _state.value.cloudOn }, full = false))
    }

    /** The player's answer to a clash: keep this side's saves; the other side's are backed up first. */
    fun pickSaves(gameDir: String, side: SteamCloudSaves.Side) {
        val clash = _state.value.clash ?: return
        if (!signedIn || _state.value.running) return
        val dir = cloudDir(gameDir) ?: return
        _state.update { it.copy(clash = null) }
        launch(qr = false, Job(AchievementList.localAchievements(gameDir), dir, full = true, pick = SaveCloud.Pick(side, clash)))
    }

    fun clashLater(later: Boolean) = _state.update { it.copy(clashLater = later) }

    /** Debug builds: shows the question without Steam, to look at the screen. Its key matches no real saves. */
    internal fun debugClash() {
        if (!BuildConfig.DEBUG) return
        val now = System.currentTimeMillis()
        _state.update { it.copy(clash = SaveCloud.Clash(now - 3_600_000, 5, now - 90_000_000, 4, "debug"), clashLater = false) }
    }

    fun setCloudOn(on: Boolean) {
        prefs.edit().putBoolean("cloudOn", on).apply()
        _state.update { it.copy(cloudOn = on, cloudNote = null, cloudError = null, clash = null) }
    }

    fun setPlayingOn(on: Boolean) {
        prefs.edit().putBoolean("playingOn", on).apply()
        _state.update { it.copy(playingOn = on) }
    }

    fun cancel() {
        cancel.cancel()
        if (ready) achievements.cancel()
    }

    /** Forgets the login on this device (Steam still lists it under its signed-in devices until removed there). */
    fun signOut() {
        cancel()
        store.clear()
        forget()
        _state.update { State(cloudOn = it.cloudOn, playingOn = it.playingOn, running = it.running) }
    }

    /**
     * The account's achievement list and unlock times go too, so nothing of the account stays
     * behind (port of Omori Dual Space 0.6.64). Achievements then shows nwcompat's offline list.
     */
    private fun forget() {
        synchronized(this) { pending = null }
        prefs.edit().remove("nickname").remove("onSteam").remove("cloudManifest").remove("cloudAt").apply()
        achievements.reset()
        unlockedFile.delete()
    }

    /** The shared code has forgotten a login that Steam no longer accepts. A newer login stays. */
    internal fun signedOut() {
        if (store.read() != null) return
        forget()
        _state.update { State(cloudOn = it.cloudOn, playingOn = it.playingOn, running = it.running, error = SIGNED_OUT) }
    }

    /**
     * Debug builds: no Steam session of any kind (sync, sign-in, playing, download, update check)
     * for as long as this process lives. `--ez steamOffline true` on MainActivity. Never stored.
     */
    @Volatile internal var debugOffline = false
    internal fun blocked(what: String): Boolean {
        if (!BuildConfig.DEBUG || !debugOffline) return false
        Log.i(TAG, "offline test: $what blocked")
        return true
    }

    // ---- one run: sign in when asked, saves, then achievements ----

    @Synchronized
    private fun launch(qr: Boolean, job: Job) {
        if (blocked(if (qr) "sign-in" else "sync")) return
        // A sync asked for while one runs (a new unlock mid-sync) runs right after it.
        if (_state.value.running) {
            if (!qr) pending = pending?.let { p -> Job(job.ids, job.saveDir ?: p.saveDir, job.full || p.full, job.extras || p.extras, job.pick ?: p.pick) } ?: job
            return
        }
        val mine = SteamCancel()
        cancel = mine
        ids = job.ids
        // Exactly what the game has now: a restored older save may have fewer.
        unlockedFile.delete()
        ids.forEach(achievements::unlock)
        val cloudDir = job.saveDir?.takeIf { _state.value.cloudOn }
        _state.update {
            it.copy(step = CONNECTING, qrUrl = null, note = null, error = null, running = true,
                cloudNote = if (cloudDir != null) null else it.cloudNote, cloudError = if (cloudDir != null) null else it.cloudError)
        }
        if (!qr && cloudDir == null) achievements.sync()
        else thread(name = "steam-account", isDaemon = true) { run(qr, job, cloudDir, mine) }
    }

    /** Signing in and the saves in one session; the achievements follow in the next one, with the same login id. */
    private fun run(qr: Boolean, job: Job, cloudDir: File?, mine: SteamCancel) {
        try {
            steam.run(if (qr) SteamSession.Scan.ALWAYS else SteamSession.Scan.NEVER, mine, ::show, { c, _ -> c.addHandler(Nickname()) }) { scope ->
                _state.update { it.copy(account = store.read()?.account, qrUrl = null) }
                if (job.extras && cloudDir != null) {
                    _state.update { it.copy(step = "Syncing saves with Steam Cloud…") }
                    syncNow(scope.client, cloudDir, job)
                }
            }
            when {
                mine.cancelled -> end(error = CANCELLED)
                job.extras -> achievements.sync()
                else -> end(note = "Signed in.") // the prologue: nothing to sync
            }
        } catch (e: Exception) {
            Log.w(TAG, "session: ${e.message ?: e.javaClass.simpleName}")
            if ((e as? SteamException)?.problem == SteamProblem.SIGNED_OUT) signedOut()
            // Once the code is approved the login is kept, also when Steam is too busy right after it.
            _state.update { it.copy(account = store.read()?.account) }
            end(error = text(e))
        }
    }

    /** A failed save sync has its own line, and doesn't stop the achievements. */
    private fun syncNow(client: `in`.dragonbra.javasteam.steam.steamclient.SteamClient, dir: File, job: Job) {
        try {
            val r = SaveCloud.run(client, dir, prefs, job.full, job.pick)
            _state.update { it.copy(cloudNote = r.note, clash = r.clash, clashLater = false, cloudError = null, cloudAt = prefs.getLong("cloudAt", 0L)) }
        } catch (e: Exception) {
            Log.w(TAG, "cloud: ${e.message ?: e.javaClass.simpleName}")
            _state.update { it.copy(cloudError = if (e is CloudException) SaveCloud.text(e) else "Steam Cloud: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    private fun end(note: String? = null, error: String? = null) {
        _state.update { it.copy(step = "", qrUrl = null, note = note, error = error, running = false) }
        val next = synchronized(this) { pending.also { pending = null } }
        if (next != null && signedIn) launch(qr = false, next)
    }

    private fun show(step: SteamStep) {
        if (step == SteamStep.Approved) {
            // Maybe another account than before: its nickname comes with the sign-in.
            prefs.edit().remove("nickname").apply()
            _state.update { it.copy(account = store.read()?.account, nickname = null) }
        }
        _state.update {
            it.copy(
                qrUrl = (step as? SteamStep.Scan)?.url,
                step = when (step) {
                    SteamStep.Connecting -> CONNECTING
                    is SteamStep.Scan -> "Scan this with the Steam app on your phone, then approve."
                    SteamStep.Approved -> "Approved. Signing in…"
                    SteamStep.SigningIn, SteamStep.Working -> "Signing in to Steam…"
                    SteamStep.TryingAnotherServer -> "Steam was busy, trying another server…"
                },
            )
        }
    }

    private fun synced(s: AchievementSync) {
        when (s) {
            AchievementSync.Running -> _state.update { it.copy(step = "Checking In Stars and Time's achievements…") }
            is AchievementSync.Failed -> {
                when ((s.cause as? SteamException)?.problem) {
                    SteamProblem.NO_LOGIN -> _state.update { it.copy(account = null) }
                    else -> if ((s.cause as? AchievementException)?.problem == AchievementProblem.STILL_LOCKED) keepOnSteam()
                }
                end(error = text(s.cause))
            }
            is AchievementSync.Done -> {
                keepOnSteam()
                end(note = when {
                    s.sent > 0 -> "Sent ${s.sent} to Steam."
                    s.unknown > 0 -> "${s.unknown} not in Steam's list (skipped)."
                    else -> "Steam is up to date."
                })
            }
        }
    }

    private fun keepOnSteam() {
        val account = achievements.onSteam()
        val have = ids.filter { it in account }.toSet()
        prefs.edit().putStringSet("onSteam", have).apply()
        _state.update { it.copy(onSteam = have) }
    }

    /** What went wrong, for the player. */
    internal fun text(e: Exception): String? = when (e) {
        is SteamException -> when (e.problem) {
            SteamProblem.ALREADY_RUNNING -> "Steam is still busy with something else. Try again in a moment."
            SteamProblem.CANCELLED -> if (signedIn || _state.value.qrUrl != null) CANCELLED else null
            SteamProblem.NO_LOGIN -> "The saved Steam login couldn't be read. Sign in again."
            SteamProblem.OFFLINE -> OFFLINE
            SteamProblem.TIMED_OUT -> "Steam didn't answer in time."
            SteamProblem.SCAN_FAILED -> "Sign-in: ${e.cause?.message ?: "Steam gave no reason."}"
            SteamProblem.BUSY -> "Steam is busy. Try again later."
            SteamProblem.SIGNED_OUT -> SIGNED_OUT
            SteamProblem.REFUSED -> "Steam refused the sign-in: ${e.result}"
        }
        is AchievementException -> when (e.problem) {
            AchievementProblem.NO_ANSWER -> "Steam didn't answer in time."
            AchievementProblem.READ_REFUSED -> "Steam didn't send In Stars and Time's achievements (result ${e.result})."
            AchievementProblem.NO_LIST -> "Steam didn't send In Stars and Time's achievements."
            AchievementProblem.STORE_REFUSED -> "Steam refused the update (result ${e.result})."
            AchievementProblem.STILL_LOCKED -> "Steam took the update but didn't unlock ${e.count} of them."
        }
        else -> "${e.javaClass.simpleName}: ${e.message}"
    }

    internal const val CONNECTING = "Connecting to Steam…"
    internal const val OFFLINE = "Couldn't reach Steam. Check the Wi-Fi."
    private const val CANCELLED = "Cancelled."
    private const val SIGNED_OUT = "Steam signed this device out. Sign in again."
}
