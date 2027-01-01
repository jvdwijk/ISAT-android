// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.networking.steam3.ProtocolTypes
import `in`.dragonbra.javasteam.steam.authentication.AuthSessionDetails
import `in`.dragonbra.javasteam.steam.authentication.IChallengeUrlChanged
import `in`.dragonbra.javasteam.steam.discovery.ServerQuality
import `in`.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.configuration.SteamConfiguration

/**
 * Connection settings for every Steam client in the apps. WebSocket only: since about 2026-12-16 Steam's TCP
 * servers refuse every sign-in with ServiceUnavailable.
 */
fun steamConfig(): SteamConfiguration =
    SteamConfiguration.create { it.withProtocolTypes(ProtocolTypes.WEB_SOCKET).withConnectionTimeout(10_000L) }

/** What [SteamSession] needs from Steam, apart from JavaSteam so the tests can play the server. */
internal interface SteamLink {
    /** Called from [pump] only. */
    interface Events {
        fun onConnected()
        fun onLoggedOn(result: EResult)
        fun onDisconnected()
    }

    val client: SteamClient
    val manager: CallbackManager
    var events: Events?
    fun connect()
    fun disconnect()
    /** [ANONYMOUS] signs in without an account. */
    fun logOn(login: SteamLogin)
    fun logOff()
    /** Makes the next [connect] pick another server. */
    fun markServerBad()
    /** Starts a QR sign-in and blocks until the player approved it. Fails when the connection drops. */
    fun scan(onUrl: (String) -> Unit): SteamLogin
    /** Waits up to [ms] for news from Steam and delivers it. */
    fun pump(ms: Long)
}

/** Steam gives public information, such as an app's newest version, without an account. */
internal val ANONYMOUS = SteamLogin("", "")

internal class JavaSteamLink(private val loginId: Int, private val deviceName: String) : SteamLink {
    private val config = steamConfig()
    override val client = SteamClient(config)
    override val manager = CallbackManager(client)
    override var events: SteamLink.Events? = null
    private val user = client.getHandler(SteamUser::class.java)!!

    init {
        manager.subscribe(ConnectedCallback::class.java) { events?.onConnected() }
        manager.subscribe(LoggedOnCallback::class.java) { events?.onLoggedOn(it.result) }
        manager.subscribe(DisconnectedCallback::class.java) { events?.onDisconnected() }
    }

    override fun connect() = client.connect()
    override fun disconnect() = client.disconnect()
    override fun logOn(login: SteamLogin) =
        if (login === ANONYMOUS) user.logOnAnonymous()
        else user.logOn(LogOnDetails(username = login.account, accessToken = login.token, shouldRememberPassword = true, loginID = loginId))
    override fun logOff() = user.logOff()
    override fun markServerBad() {
        client.currentEndpoint?.let { client.servers.tryMark(it, config.protocolTypes, ServerQuality.BAD) }
    }

    override fun scan(onUrl: (String) -> Unit): SteamLogin {
        val s = client.authentication.beginAuthSessionViaQR(AuthSessionDetails().apply {
            deviceFriendlyName = deviceName
            persistentSession = true
        }).get()
        s.challengeUrlChanged = IChallengeUrlChanged { c -> c?.challengeUrl?.let(onUrl) }
        onUrl(s.challengeUrl)
        val r = s.pollingWaitForResult().get()
        return SteamLogin(r.accountName, r.refreshToken)
    }

    override fun pump(ms: Long) { manager.runWaitCallbacks(ms) }
}
