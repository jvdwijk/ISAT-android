// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import android.os.Process
import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.base.IPacketMsg
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.enums.EPersonaState
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserver.CMsgClientGamesPlayed
import `in`.dragonbra.javasteam.steam.handlers.ClientMsgHandler
import `in`.dragonbra.javasteam.steam.handlers.steamfriends.SteamFriends
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOffCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.PlayingSessionStateCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager

/**
 * Shows a game as being played on Steam, which also counts Steam's play time. [start] when the game comes on screen,
 * [stop] when it leaves (sleep, app switch, quit). Steam counts the time between our two messages, so offline play
 * isn't counted. Without a network the game never notices; this keeps trying.
 *
 * Another device playing on the same account always wins: we wait for it, and when Steam signs us off for it we stay
 * away until the next [start].
 *
 * Give [session] its own login id, or a sync while playing ends this one. Check the app's own "show as playing"
 * setting before [start].
 */
class SteamPresence internal constructor(
    private val session: SteamSession,
    private val log: (String) -> Unit,
    /** Steam no longer accepts the saved login; it has been forgotten. On a background thread. */
    private val onSignedOut: () -> Unit,
    private val waits: LongArray,
    private val settle: Long = 2_000,
) {
    constructor(session: SteamSession, log: (String) -> Unit = {}, onSignedOut: () -> Unit = {}) : this(session, log, onSignedOut, WAITS)

    private class Run(val appId: Int) {
        val cancel = SteamCancel()
        @Volatile var takenOver = false
    }

    private var run: Run? = null
    private var thread: Thread? = null

    /** [onOnline]: called on our thread each time Steam is reached, to start sending what was missed offline. Return quickly. */
    @Synchronized
    fun start(appId: Int, onOnline: () -> Unit = {}) {
        if (run?.appId == appId) return
        run?.cancel?.cancel()
        val r = Run(appId)
        run = r
        val before = thread
        thread = Thread({
            before?.join() // two sessions with one login id push each other out
            try { loop(r, onOnline) } finally { ended(r) }
        },"steam-presence").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop() {
        run?.cancel?.cancel()
        run = null
    }

    /** We gave up by ourselves (no login, another device): the next [start] must work, also for the same game. */
    @Synchronized
    private fun ended(r: Run) { if (run === r) run = null }

    /** Before the process ends: [stop], with at most [ms] to tell Steam. */
    fun finish(ms: Long) {
        stop()
        val t = synchronized(this) { thread }
        if (ms > 0) t?.join(ms) // join(0) would wait forever
    }

    private fun loop(r: Run, onOnline: () -> Unit) {
        var attempt = 0
        while (!r.cancel.cancelled) {
            val began = System.nanoTime()
            try {
                session.run(SteamSession.Scan.NEVER, r.cancel, setup = { c, m -> listen(r, c, m) }) { play(r, it, onOnline) }
            } catch (e: Exception) {
                val p = (e as? SteamException)?.problem
                if (p != SteamProblem.CANCELLED) log("presence: ${(e as? SteamException)?.message ?: e.javaClass.simpleName}")
                if (p == SteamProblem.SIGNED_OUT) onSignedOut()
                if (p == SteamProblem.SIGNED_OUT || p == SteamProblem.NO_LOGIN) return
            }
            if (r.takenOver) return
            // A session that held for a while starts the waits over.
            if (System.nanoTime() - began > 120_000_000_000L) attempt = 0
            val until = System.nanoTime() + waits[minOf(attempt++, waits.size - 1)] * 1_000_000
            while (!r.cancel.cancelled && System.nanoTime() - until < 0) Thread.sleep(50)
        }
    }

    @Volatile private var blocked = false

    private fun listen(r: Run, client: SteamClient, manager: CallbackManager) {
        blocked = false
        client.addHandler(PlayingStateHandler())
        manager.subscribe(PlayingSessionStateCallback::class.java) { cb ->
            log("presence: Steam says blocked=${cb.isPlayingBlocked} app=${cb.playingAppID}")
            blocked = cb.isPlayingBlocked
        }
        manager.subscribe(LoggedOffCallback::class.java) { cb ->
            log("presence: signed off, ${cb.result}")
            if (cb.result == EResult.LoggedInElsewhere) r.takenOver = true
        }
    }

    private fun play(r: Run, steam: SteamScope, onOnline: () -> Unit) {
        log("presence: signed in")
        onOnline()
        var reported = false
        // By then Steam has told us if another device is playing.
        val from = System.nanoTime() + settle * 1_000_000
        while (steam.active && !r.takenOver) {
            if (reported && blocked) {
                report(steam.client, null)
                reported = false
            } else if (!reported && !blocked && System.nanoTime() - from >= 0) {
                steam.client.getHandler(SteamFriends::class.java)?.setPersonaState(EPersonaState.Online)
                report(steam.client, r.appId)
                reported = true
            }
            Thread.sleep(50)
        }
        if (reported && steam.connected) report(steam.client, null)
    }

    private fun report(client: SteamClient, appId: Int?) {
        val msg = ClientMsgProtobuf<CMsgClientGamesPlayed.Builder>(CMsgClientGamesPlayed::class.java, EMsg.ClientGamesPlayedWithDataBlob)
        if (appId != null) msg.body.addGamesPlayed(CMsgClientGamesPlayed.GamePlayed.newBuilder().setGameId(appId.toLong()).setProcessId(Process.myPid()))
        client.send(msg)
        log(if (appId != null) "presence: told Steam app $appId is running" else "presence: told Steam the game stopped")
    }

    private companion object {
        /** Waits between tries; the last one repeats. */
        val WAITS = longArrayOf(3_000, 5_000, 10_000, 20_000, 30_000, 60_000)
    }
}

/** Tells us when another device is playing on this account. JavaSteam (1.8.0) has the callback, but no handler that sends it. */
internal class PlayingStateHandler : ClientMsgHandler() {
    override fun handleMsg(packetMsg: IPacketMsg) {
        if (packetMsg.msgType == EMsg.ClientPlayingSessionState) client.postCallback(PlayingSessionStateCallback(packetMsg))
    }
}
