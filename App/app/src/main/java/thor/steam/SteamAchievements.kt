// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import `in`.dragonbra.javasteam.base.ClientMsgProtobuf
import `in`.dragonbra.javasteam.base.IPacketMsg
import `in`.dragonbra.javasteam.enums.EMsg
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientGetUserStats
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientGetUserStatsResponse
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientStoreUserStats2
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesClientserverUserstats.CMsgClientStoreUserStatsResponse
import `in`.dragonbra.javasteam.steam.handlers.ClientMsgHandler
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.types.KeyValue
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** What Steam calls an achievement. [name] is null until Steam's list has been read once. */
class AchievementText(val name: String?, val description: String)

/** How a [SteamAchievements.sync] goes. The app turns these into its own text. */
sealed interface AchievementSync {
    data object Running : AchievementSync
    /**
     * Steam has everything it can have. [sent]: new on Steam, and seen there afterwards. [unknown]: not in Steam's
     * list, skipped. [held]: would have been sent, but this was a dry run.
     */
    class Done(val sent: Int, val unknown: Int, val held: Int = 0) : AchievementSync
    /** A [SteamException], an [AchievementException], or something unexpected. Everything stays kept for the next time. */
    class Failed(val cause: Exception) : AchievementSync
}

enum class AchievementProblem {
    NO_ANSWER,
    /** Steam didn't give the achievements, see [AchievementException.result]. */
    READ_REFUSED,
    /** Steam's answer held no list of achievements. */
    NO_LIST,
    /** Steam didn't take the new ones, see [AchievementException.result]. */
    STORE_REFUSED,
    /** Steam took them, but [AchievementException.count] are still locked. */
    STILL_LOCKED,
}

class AchievementException(val problem: AchievementProblem, val result: Int = 0, val count: Int = 0) :
    Exception("Achievements: $problem" + (if (result != 0) " ($result)" else "") + (if (count != 0) " ($count)" else ""))

/**
 * A game's achievements on Steam. [unlock] keeps one on this device first, so it also works offline; [sync] then sends
 * what Steam doesn't have yet and reads back to check. Nothing is ever cleared on Steam. An unlock on Steam can't be
 * undone, so tests must use [dryRun].
 *
 * Keep [unlockedFile] out of the game's save folder: cloud saves would copy it to other devices. Give [session] its own
 * login id. Showing a new unlock is up to the app. Use it from one process only.
 */
class SteamAchievements internal constructor(
    private val session: SteamSession,
    private val appId: Int,
    /** Unlocked on this device: id and time (ms), as JSON. */
    private val unlockedFile: File,
    /** What the account had at the last sync, one id per line. */
    private val onSteamFile: File,
    /** Steam's own list and when the account unlocked each ("unlocks": stat, bit, seconds), for [describe]. */
    private val listFile: File,
    /** Gets numbers only, never names of achievements. */
    private val log: (String) -> Unit,
    /** True: read from Steam, never write to it. Asked right before writing. */
    private val dryRun: () -> Boolean,
    /** Steam no longer accepts the saved login; it has been forgotten. On a background thread. */
    private val onSignedOut: () -> Unit,
    /** On a background thread. */
    private val onSync: (AchievementSync) -> Unit,
    private val newStats: (SteamClient) -> UserStats,
) {
    constructor(
        session: SteamSession, appId: Int, unlockedFile: File, onSteamFile: File, listFile: File,
        log: (String) -> Unit = {}, dryRun: () -> Boolean = { false }, onSignedOut: () -> Unit = {}, onSync: (AchievementSync) -> Unit = {},
    ) : this(session, appId, unlockedFile, onSteamFile, listFile, log, dryRun, onSignedOut, onSync, { c -> SteamUserStats(appId).also(c::addHandler) })

    private var current: SteamCancel? = null
    private var again = false

    /** Unlocked on this device, with when (ms). */
    @Synchronized
    fun unlocked(): Map<String, Long> = runCatching {
        val o = JSONObject(unlockedFile.readText())
        o.keys().asSequence().associateWith { o.optLong(it) }
    }.getOrDefault(emptyMap())

    /** What the account had at the last sync, also from other devices. */
    @Synchronized
    fun onSteam(): Set<String> = runCatching { onSteamFile.readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet())

    /** The game unlocked [id]. False when this device already had it. Call [sync] afterwards. */
    @Synchronized
    fun unlock(id: String): Boolean {
        if (id.isBlank()) return false
        val all = unlocked()
        if (id in all) return false
        val o = JSONObject(all).put(id, System.currentTimeMillis())
        runCatching { writeWhole(unlockedFile, o.toString().toByteArray()) }.onFailure { log("achievements: not kept, ${it.javaClass.simpleName}") }
        return true
    }

    /** Steam's (English) name and description, from the list kept by the last [sync]. */
    fun describe(id: String): AchievementText = runCatching {
        val stats = JSONObject(listFile.readText()).getJSONObject("schema").getJSONObject("stats")
        for (s in stats.keys()) {
            val bits = stats.optJSONObject(s)?.optJSONObject("bits") ?: continue
            for (b in bits.keys()) {
                val bit = bits.optJSONObject(b) ?: continue
                if (bit.optString("name") != id) continue
                val display = bit.optJSONObject("display")
                fun text(key: String) = display?.optJSONObject(key)?.optString("english").orEmpty()
                return@runCatching AchievementText(text("name").ifBlank { null }, text("desc"))
            }
        }
        null
    }.getOrNull() ?: AchievementText(null, "")

    /** Sends what Steam doesn't have yet and refreshes its list, in the background. During a sync: once more after it. */
    @Synchronized
    fun sync() {
        if (current != null) { again = true; return }
        val cancel = SteamCancel()
        current = cancel
        thread(name = "steam-achievements", isDaemon = true) { syncNow(cancel) }
    }

    /** Stops a running sync; it then ends as Failed. What it was about stays kept for the next one. */
    @Synchronized
    fun cancel() {
        current?.cancel()
        again = false
    }

    /** At sign-out: forgets what the account had and stops a running sync. What this device unlocked stays. */
    @Synchronized
    fun reset() {
        cancel()
        onSteamFile.delete()
        listFile.delete()
    }

    private fun syncNow(cancel: SteamCancel) {
        try {
            onSync(AchievementSync.Running)
            val end = try {
                lateinit var stats: UserStats
                session.run(SteamSession.Scan.NEVER, cancel, setup = { c, _ -> stats = newStats(c) }) { send(it, stats, cancel) }
            } catch (e: Exception) {
                if ((e as? SteamException)?.problem == SteamProblem.SIGNED_OUT) onSignedOut()
                AchievementSync.Failed(e)
            }
            log(when (end) {
                is AchievementSync.Done -> "achievements: sent ${end.sent}, held ${end.held}, unknown ${end.unknown}"
                is AchievementSync.Failed -> "achievements: ${end.cause.message ?: end.cause.javaClass.simpleName}"
                AchievementSync.Running -> ""
            })
            onSync(end)
        } finally {
            val more = synchronized(this) {
                current = null
                again.also { again = false }
            }
            if (more) sync()
        }
    }

    private fun send(steam: SteamScope, stats: UserStats, cancel: SteamCancel): AchievementSync {
        val ids = unlocked().keys
        val before = read(steam, stats, cancel)
        val todo = ids.filter { it in before.places && it !in before.unlocked }
        val unknown = ids.count { it !in before.places }
        if (todo.isEmpty()) return AchievementSync.Done(0, unknown)
        if (dryRun()) return AchievementSync.Done(0, unknown, held = todo.size)
        // A stat holds up to 32 achievements, one per bit: keep what Steam has and add ours.
        val values = HashMap<Int, Int>()
        for (id in todo) {
            val (stat, bit) = before.places.getValue(id)
            values[stat] = (values[stat] ?: before.bits(stat)) or (1 shl bit)
        }
        val result = stats.store(before.crc, values) { steam.active }
        if (result != EResult.OK.code()) throw AchievementException(AchievementProblem.STORE_REFUSED, result)
        val after = read(steam, stats, cancel)
        val locked = todo.count { it !in after.unlocked }
        if (locked > 0) throw AchievementException(AchievementProblem.STILL_LOCKED, count = locked)
        return AchievementSync.Done(todo.size, unknown)
    }

    private fun read(steam: SteamScope, stats: UserStats, cancel: SteamCancel): Account {
        val a = Account(stats.read { steam.active })
        log("achievements: Steam shows ${a.unlocked.size} of ${a.places.size} unlocked")
        synchronized(this) {
            if (cancel.cancelled) throw SteamException(SteamProblem.CANCELLED) // after a reset this is the old account's
            writeWhole(onSteamFile, a.unlocked.joinToString("\n").toByteArray())
            writeWhole(listFile, JSONObject().put("time", System.currentTimeMillis()).put("schema", tree(a.schema)).put("unlocks", a.unlockTimes()).toString().toByteArray())
        }
        return a
    }

    private fun tree(k: KeyValue): Any =
        if (k.children.isEmpty()) k.value ?: "" else JSONObject().apply { k.children.forEach { put(it.name ?: "", tree(it)) } }
}

/** The achievements of the account, as Steam sent them. */
private class Account(private val r: CMsgClientGetUserStatsResponse) {
    val schema = KeyValue()
    val crc get() = r.crcStats
    /** Achievement id -> its stat and the bit in there. */
    val places = HashMap<String, Pair<Int, Int>>()
    val unlocked: Set<String>

    init {
        if (r.eresult != EResult.OK.code()) throw AchievementException(AchievementProblem.READ_REFUSED, r.eresult)
        val read = r.hasSchema() && runCatching { schema.tryReadAsBinary(ByteArrayInputStream(r.schema.toByteArray())) }.getOrDefault(false)
        if (read) for (stat in schema["stats"].children) {
            val s = stat.name?.toIntOrNull() ?: continue
            for (bit in stat["bits"].children) {
                val b = bit.name?.toIntOrNull()?.takeIf { it in 0..31 } ?: continue
                bit["name"].value?.let { places[it] = s to b }
            }
        }
        if (places.isEmpty()) throw AchievementException(AchievementProblem.NO_LIST)
        unlocked = places.filterValues { (s, b) -> times(s) and (1 shl b) != 0 }.keys.toSet()
    }

    /** Everything Steam has in [stat]: its value, and the bits that have an unlock time. */
    fun bits(stat: Int) = (r.statsList.firstOrNull { it.statId == stat }?.statValue ?: 0) or times(stat)

    /** Stat -> bit -> when (seconds). */
    fun unlockTimes() = JSONObject().apply {
        for (block in r.achievementBlocksList) put(block.achievementId.toString(), JSONObject().apply {
            block.unlockTimeList.forEachIndexed { b, t -> if (t != 0) put(b.toString(), t.toLong() and 0xFFFFFFFFL) }
        })
    }

    private fun times(stat: Int): Int {
        var mask = 0
        r.achievementBlocksList.firstOrNull { it.achievementId == stat }?.unlockTimeList?.forEachIndexed { b, t -> if (t != 0 && b < 32) mask = mask or (1 shl b) }
        return mask
    }
}

/** The two questions to Steam, apart so the tests can answer them. Both block; they fail when [active] turns false. */
internal interface UserStats {
    fun read(active: () -> Boolean): CMsgClientGetUserStatsResponse
    /** Returns Steam's result code. */
    fun store(crc: Int, values: Map<Int, Int>, active: () -> Boolean): Int
}

internal class SteamUserStats(private val appId: Int, private val timeout: Long = 30_000) : ClientMsgHandler(), UserStats {
    private val answers = LinkedBlockingQueue<Any>()

    override fun handleMsg(packetMsg: IPacketMsg) {
        when (packetMsg.msgType) {
            EMsg.ClientGetUserStatsResponse -> {
                val r = ClientMsgProtobuf<CMsgClientGetUserStatsResponse.Builder>(CMsgClientGetUserStatsResponse::class.java, packetMsg).body.build()
                if (r.gameId == appId.toLong()) answers += r
            }
            EMsg.ClientStoreUserStatsResponse -> {
                val r = ClientMsgProtobuf<CMsgClientStoreUserStatsResponse.Builder>(CMsgClientStoreUserStatsResponse::class.java, packetMsg).body.build()
                if (r.gameId == appId.toLong()) answers += r
            }
            else -> {}
        }
    }

    private fun me() = client.steamID?.convertToUInt64() ?: throw AchievementException(AchievementProblem.NO_ANSWER)

    override fun read(active: () -> Boolean): CMsgClientGetUserStatsResponse {
        val msg = ClientMsgProtobuf<CMsgClientGetUserStats.Builder>(CMsgClientGetUserStats::class.java, EMsg.ClientGetUserStats)
        msg.body.setGameId(appId.toLong()).setSchemaLocalVersion(-1).setCrcStats(0).setSteamIdForUser(me())
        answers.clear()
        client.send(msg)
        return answer(active)
    }

    override fun store(crc: Int, values: Map<Int, Int>, active: () -> Boolean): Int {
        val msg = ClientMsgProtobuf<CMsgClientStoreUserStats2.Builder>(CMsgClientStoreUserStats2::class.java, EMsg.ClientStoreUserStats2)
        msg.body.setGameId(appId.toLong()).setSettorSteamId(me()).setSetteeSteamId(me()).setCrcStats(crc).setExplicitReset(false)
        for ((stat, v) in values) msg.body.addStats(CMsgClientStoreUserStats2.Stats.newBuilder().setStatId(stat).setStatValue(v))
        answers.clear()
        client.send(msg)
        return answer<CMsgClientStoreUserStatsResponse>(active).eresult
    }

    /** The next answer of this kind. */
    internal inline fun <reified T> answer(active: () -> Boolean): T {
        val until = System.nanoTime() + timeout * 1_000_000
        while (active() && System.nanoTime() - until < 0) {
            val a = answers.poll(100, TimeUnit.MILLISECONDS)
            if (a is T) return a
        }
        throw AchievementException(AchievementProblem.NO_ANSWER)
    }
}
