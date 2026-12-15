package com.aynstars.companion

import android.util.Log
import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.base.IPacketMsg
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.enums.EPersonaState
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserver.CMsgClientGamesPlayed
import `in`.dragonbra.javasteam.steam.handlers.ClientMsgHandler
import `in`.dragonbra.javasteam.steam.handlers.steamfriends.SteamFriends
import `in`.dragonbra.javasteam.steam.handlers.steamfriends.callback.PersonaStatesCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOffCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.PlayingSessionStateCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.configuration.SteamConfiguration

/**
 * "In-Game: In Stars and Time" on Steam, and with it Steam's play time (player, 2026-12-15).
 * A Steam session that stays open while the game is on screen: [start] in GameActivity.onResume,
 * [stop] in onPause (sleep, app switch, quit). Steam counts the time itself between our two
 * "games played" messages, so offline play isn't counted.
 *
 * Separate from [SteamAccount]'s short sync sessions, with its own login id: the same id would
 * make Steam replace one session with the other. No network: the game never notices; this keeps
 * retrying. Playing something on another device: we wait, and never kick that session.
 */
object SteamPresence {
    private const val TAG = "ASAT-steam"
    private const val APP_ID = 1677310
    private const val LOGIN_ID = 0x41534150 // "ASAP" (SteamAccount uses "ASAT")
    /** Waits between connection attempts; the last one repeats. */
    private val BACKOFF = longArrayOf(3_000, 5_000, 10_000, 20_000, 30_000, 60_000)
    /** Answers that a retry can't fix: the login is no longer good (SteamAccount's sync reports it). */
    private val LOGIN_BAD = setOf(EResult.InvalidPassword, EResult.AccessDenied, EResult.Expired, EResult.Revoked, EResult.InvalidSignature)

    private class Run { @Volatile var active = true }
    private var run: Run? = null

    /** [onOnline]: called (on our thread) each time Steam is reached, to send what was missed offline. */
    @Synchronized
    fun start(onOnline: () -> Unit) {
        if (run != null || !SteamAccount.signedIn || !SteamAccount.state.value.playingOn) return
        val r = Run()
        run = r
        Thread({ loop(r, onOnline) }, "steam-presence").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun stop() {
        run?.active = false
        run = null
    }

    private fun loop(r: Run, onOnline: () -> Unit) {
        var attempt = 0
        while (r.active) {
            val began = System.currentTimeMillis()
            val again = try {
                session(r, onOnline)
            } catch (e: Throwable) {
                Log.w(TAG, "presence: ${e.javaClass.simpleName}")
                true
            }
            if (!again) break
            // A session that held for a while starts the waits over.
            if (System.currentTimeMillis() - began > 120_000) attempt = 0
            val until = System.currentTimeMillis() + BACKOFF[minOf(attempt++, BACKOFF.size - 1)]
            while (r.active && System.currentTimeMillis() < until) Thread.sleep(200)
        }
    }

    /** One connection, until [stop] or a disconnect. False = don't try again. */
    private fun session(r: Run, onOnline: () -> Unit): Boolean {
        val (account, token) = SteamAccount.login() ?: return false
        val client = SteamClient(SteamConfiguration.createDefault())
        val manager = CallbackManager(client)
        val user = client.getHandler(SteamUser::class.java)!!
        val friends = client.getHandler(SteamFriends::class.java)!!
        var closed = false
        var retry = true
        var loggedOnAt = 0L
        var blocked = false
        var reported = false

        fun report(playing: Boolean) {
            val msg = ClientMsgProtobuf<CMsgClientGamesPlayed.Builder>(CMsgClientGamesPlayed::class.java, EMsg.ClientGamesPlayedWithDataBlob)
            if (playing) msg.body.addGamesPlayed(CMsgClientGamesPlayed.GamePlayed.newBuilder().setGameId(APP_ID.toLong()).setProcessId(android.os.Process.myPid()))
            client.send(msg)
            reported = playing
            Log.i(TAG, if (playing) "presence: told Steam the game is running" else "presence: told Steam the game stopped")
        }

        manager.subscribe(ConnectedCallback::class.java) {
            user.logOn(LogOnDetails(username = account, accessToken = token, shouldRememberPassword = true, loginID = LOGIN_ID))
        }
        manager.subscribe(LoggedOnCallback::class.java) { cb ->
            if (cb.result == EResult.OK) {
                loggedOnAt = System.currentTimeMillis()
                Log.i(TAG, "presence: signed in")
                onOnline()
            } else {
                Log.w(TAG, "presence: sign-in answer ${cb.result}")
                if (cb.result in LOGIN_BAD) retry = false
                client.disconnect()
            }
        }
        // JavaSteam 1.5.0's own handlers don't pass this message on.
        client.addHandler(object : ClientMsgHandler() {
            override fun handleMsg(packetMsg: IPacketMsg) {
                if (packetMsg.msgType == EMsg.ClientPlayingSessionState) client.postCallback(PlayingSessionStateCallback(packetMsg))
            }
        })
        // Steam's own view of us, in the log: the app id it shows this account playing.
        var seenApp = -1
        manager.subscribe(PersonaStatesCallback::class.java) { cb ->
            if (cb.friendID == user.steamID && cb.gameAppID != seenApp) {
                seenApp = cb.gameAppID
                Log.i(TAG, "presence: Steam shows us playing app=$seenApp")
            }
        }
        // Another device playing on this account: take our report back and wait for it to finish.
        manager.subscribe(PlayingSessionStateCallback::class.java) { cb ->
            Log.i(TAG, "presence: Steam says blocked=${cb.isPlayingBlocked} app=${cb.playingAppID}")
            blocked = cb.isPlayingBlocked
            if (blocked && reported) report(false)
        }
        manager.subscribe(LoggedOffCallback::class.java) { cb -> Log.i(TAG, "presence: signed off, ${cb.result}") }
        manager.subscribe(DisconnectedCallback::class.java) { closed = true }

        client.connect()
        val connectBy = System.currentTimeMillis() + 45_000
        while (r.active && !closed) {
            manager.runWaitCallbacks(200L)
            val now = System.currentTimeMillis()
            if (loggedOnAt == 0L) {
                if (now > connectBy) break
            } else if (!reported && !blocked && !closed && now - loggedOnAt > 2_000) {
                // 2 s after sign-in: Steam has told us by then if another device is playing.
                friends.setPersonaState(EPersonaState.Online)
                report(true)
                user.steamID?.let { friends.requestFriendInfo(it) }
            }
        }
        if (!closed) {
            if (loggedOnAt > 0L) {
                if (reported) report(false)
                user.logOff()
                val by = System.currentTimeMillis() + 2_000
                while (!closed && System.currentTimeMillis() < by) manager.runWaitCallbacks(100L)
            }
            client.disconnect()
        }
        return retry
    }
}
