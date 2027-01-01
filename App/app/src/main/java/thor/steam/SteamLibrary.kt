// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.handlers.steamapps.License
import `in`.dragonbra.javasteam.steam.handlers.steamapps.PICSRequest
import `in`.dragonbra.javasteam.steam.handlers.steamapps.SteamApps
import `in`.dragonbra.javasteam.steam.handlers.steamapps.callback.LicenseListCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.types.KeyValue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One set of a game's files on Steam, with its newest public version ([gid]). */
data class SteamDepot(
    val id: Int,
    /** Steam's list, such as "windows"; empty: for all. */
    val os: String,
    /** Empty: for all. */
    val lang: String,
    val gid: Long,
    /** On disk, 0 when Steam doesn't say. */
    val size: Long,
    /** To download, 0 when Steam doesn't say. */
    val download: Long,
)

/** What Steam says about games, and which of them the account has. Everything blocks. */
object SteamLibrary {
    /** An app's public information, or null when Steam has none. Works in an anonymous session too. */
    fun info(client: SteamClient, appId: Int): KeyValue? {
        val res = apps(client).picsGetProductInfo(listOf(PICSRequest(appId)), emptyList()).toFuture().get(60, TimeUnit.SECONDS)
        return res.results.flatMap { it.apps.values }.firstOrNull { it.id == appId }?.keyValues?.let(::root)
    }

    /** Steam's answer has the app's information at the top, or under "appinfo". */
    internal fun root(kv: KeyValue): KeyValue = if (kv["appinfo"] === KeyValue.INVALID) kv else kv["appinfo"]

    /** Every depot with a public version, from [info]. */
    fun depots(info: KeyValue): List<SteamDepot> = info["depots"].children.mapNotNull { d ->
        val id = d.name?.toIntOrNull() ?: return@mapNotNull null
        val pub = d["manifests"]["public"]
        val gid = (pub["gid"].value ?: pub.value)?.toLongOrNull() ?: return@mapNotNull null
        SteamDepot(id, d["config"]["oslist"].value.orEmpty(), d["config"]["language"].value.orEmpty(), gid,
            pub["size"].value?.toLongOrNull() ?: 0L, pub["download"].value?.toLongOrNull() ?: 0L)
    }

    /** The depot with the Windows files in English, for games that have one: made for Windows and for all languages first. */
    fun windowsDepot(depots: List<SteamDepot>): SteamDepot? =
        depots.filter { (it.os.isEmpty() || "windows" in it.os) && (it.lang.isEmpty() || it.lang == "english") }
            .sortedWith(compareBy({ "windows" !in it.os }, { it.lang.isNotEmpty() }))
            .firstOrNull()

    /** Which of [appIds] the account has. Without it a download quietly fetches nothing, so check first. */
    fun owned(client: SteamClient, licenses: List<License>, appIds: Set<Int>): Set<Int> {
        val found = HashSet<Int>()
        for (batch in licenses.map { PICSRequest(it.packageID, it.accessToken) }.chunked(400)) {
            val res = apps(client).picsGetProductInfo(emptyList(), batch).toFuture().get(60, TimeUnit.SECONDS)
            for (p in res.results.flatMap { it.packages.values }) p.keyValues["appids"].children.mapTo(found) { it.asInteger() }
            if (found.containsAll(appIds)) break
        }
        return appIds intersect found
    }

    private fun apps(client: SteamClient) = client.getHandler(SteamApps::class.java)!!
}

/** The account's licenses, which Steam sends by itself after the sign-in. Call [listen] in a session's setup. */
class SteamLicenses {
    private val list = CompletableFuture<List<License>>()

    fun listen(@Suppress("UNUSED_PARAMETER") client: SteamClient, manager: CallbackManager) {
        manager.subscribe(LicenseListCallback::class.java) { got(it.result, it.licenseList) }
    }

    internal fun got(result: EResult, licenses: List<License>) {
        if (result == EResult.OK) list.complete(licenses) else list.completeExceptionally(SteamException(SteamProblem.REFUSED, result))
    }

    /** Waits for them. Fails when the session ends first. */
    fun get(steam: SteamScope, seconds: Int = 30): List<License> {
        repeat(seconds * 5) {
            if (!steam.active) throw SteamException(if (steam.cancelled) SteamProblem.CANCELLED else SteamProblem.OFFLINE)
            try { return list.get(200, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) {} catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
        }
        throw SteamException(SteamProblem.TIMED_OUT)
    }
}
