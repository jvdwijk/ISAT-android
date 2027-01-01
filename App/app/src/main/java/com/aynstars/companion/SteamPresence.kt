package com.aynstars.companion

import android.util.Log

/**
 * "In-Game: In Stars and Time" on Steam, and with it Steam's play time (player, 2026-12-15).
 * A Steam session that stays open while the game is on screen: [start] in GameActivity.onResume,
 * [stop] in onPause (sleep, app switch, quit). Steam counts the time itself, so offline play
 * isn't counted. The work is the shared code in thor/steam.
 */
object SteamPresence {
    private const val TAG = "ASAT-steam"
    /** Not SteamAccount's or the download's: the same id would make Steam replace one session with the other. */
    private const val LOGIN_ID = 0x41534150 // "ASAP"

    private val presence by lazy {
        thor.steam.SteamPresence(SteamAccount.session(LOGIN_ID), { Log.i(TAG, it) }, SteamAccount::signedOut)
    }

    /** [onOnline]: called (on our thread) each time Steam is reached, to send what was missed offline. */
    fun start(game: Game, onOnline: () -> Unit) {
        if (SteamAccount.blocked("playing")) return
        if (SteamAccount.signedIn && SteamAccount.state.value.playingOn) presence.start(game.appId, onOnline)
    }

    fun stop() {
        if (SteamAccount.ready) presence.stop()
    }
}
