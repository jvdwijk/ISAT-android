// SPDX-License-Identifier: MIT
// Shared code from Thor-Steam. Change it there and run sync.js, not in an app's copy.
package thor.steam

import android.content.SharedPreferences
import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.WireFormat
import `in`.dragonbra.javasteam.base.PacketClientMsgProtobuf
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.protobufs.steamclient.SteammessagesUnifiedBaseSteamclient.NoResponse
import `in`.dragonbra.javasteam.steam.handlers.steamunifiedmessages.SteamUnifiedMessages
import `in`.dragonbra.javasteam.steam.handlers.steamunifiedmessages.UnifiedService
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.types.KeyValue
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

enum class CloudProblem {
    /** Steam said no to a question, see [CloudException.message]. */
    REFUSED,
    /** A save didn't come in, or came in damaged. Nothing was changed on either side. */
    DOWNLOAD_FAILED,
    /** A backup couldn't be made, so nothing was changed on either side. */
    BACKUP_FAILED,
    /** A save couldn't be written here. The backup has the old ones. */
    WRITE_FAILED,
    /** Steam took only a part of the saves. The next sync sends the rest. */
    UPLOAD_FAILED,
}

/** [file] is apart from the message: a save's name can be a spoiler. */
class CloudException(val problem: CloudProblem, detail: String, val file: String? = null, cause: Throwable? = null) :
    IOException("Steam Cloud: $problem, $detail", cause)

/** Where a game's saves are on Steam, from Steam's own information about the game. */
class CloudRule(val root: String, val path: String, val pattern: Regex) {
    /** How Steam writes the folder: "%GameInstall%www/save/". */
    val prefix get() = "%" + (if (root.equals("gameinstall", true)) "GameInstall" else root) + "%" + (if (path.isEmpty()) "" else "$path/")

    companion object {
        /** From [SteamLibrary.info]. Empty: the game has no Steam Cloud saves, or keeps them without rules. */
        fun of(info: KeyValue): List<CloudRule> = info["ufs"]["savefiles"].children.mapNotNull { r ->
            val root = r["root"].value ?: return@mapNotNull null
            val glob = r["pattern"].value?.takeIf { it.isNotBlank() } ?: "*"
            CloudRule(root, r["path"].value.orEmpty().replace('\\', '/').trim('/'),
                Regex(glob.split('*').joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE))
        }
    }
}

/** Keeps saves before they are replaced. Throw when that fails: then nothing is replaced. */
interface CloudBackups {
    /** All of this device's saves, before Steam's replace some of them. */
    fun device(saves: List<File>)
    /** Steam's saves, before this device's replace them. [chosen]: the player picked this device's side, and these are all of Steam's. */
    fun steam(saves: List<SteamCopy>, chosen: Boolean)
}

class SteamCopy(val name: String, val data: ByteArray, val time: Long)

/** Every backup is a dated folder in [root]. The newest [keep] of each automatic kind stay, and every set that the player didn't pick. */
class DatedBackups(private val root: File, private val keep: Int = 10) : CloudBackups {
    override fun device(saves: List<File>) = save(DEVICE, saves.map { SteamCopy(it.name, it.readBytes(), it.lastModified()) })
    override fun steam(saves: List<SteamCopy>, chosen: Boolean) = save(if (chosen) NOT_PICKED else STEAM, saves)

    private fun save(kind: String, saves: List<SteamCopy>) {
        fun all() = root.listFiles { f -> f.isDirectory && NAME.matchEntire(f.name)?.groupValues?.get(1) == kind }.orEmpty().sortedByDescending { it.name }
        fun at(t: Long) = File(root, kind + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(t)))
        // Several in one second: each a second later than the one before, so that the newest stays the newest.
        val now = System.currentTimeMillis()
        val taken = all().map { it.name }.toSet()
        val target = at(now + ((60 downTo 0).firstOrNull { at(now + it * 1000L).name in taken } ?: -1).plus(1) * 1000L)
        // Under another name until it's whole, so that half a backup never looks like one.
        val part = File(root, target.name + ".part")
        try {
            part.deleteRecursively()
            if (!part.mkdirs()) throw IOException("no folder")
            for (s in saves) File(part, s.name).apply { writeBytes(s.data); setLastModified(s.time) }
            if (!part.renameTo(target)) throw IOException("no folder")
        } finally { part.deleteRecursively() }
        if (kind != NOT_PICKED) (all() - target).drop(keep - 1).forEach { it.deleteRecursively() }
    }

    companion object {
        const val DEVICE = "before-cloud_"
        const val STEAM = "cloud-before-upload_"
        const val NOT_PICKED = "from-steam_"
        private val NAME = Regex("""($DEVICE|$STEAM|$NOT_PICKED)\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d""")
    }
}

/** What the last sync left behind, per game: each save's checksum. [suffix] keeps games in one app apart. */
class CloudRecord(private val prefs: SharedPreferences, private val suffix: String = "") {
    internal fun saves(): MutableMap<String, String> {
        val o = runCatching { JSONObject(prefs.getString("cloudManifest$suffix", null) ?: "{}") }.getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
    }
    internal fun write(saves: Map<String, String>) = prefs.edit().putString("cloudManifest$suffix", JSONObject(saves).toString()).apply()
    internal fun synced() = prefs.edit().putLong("cloudAt$suffix", System.currentTimeMillis()).apply()
    /** When the last sync went right to the end, or 0. */
    val syncedAt get() = prefs.getLong("cloudAt$suffix", 0L)

    /** True when [save] is as it was after the last sync, false when it changed since, null when it never took part. */
    fun inSync(save: File): Boolean? {
        val was = saves().entries.firstOrNull { it.key.equals(save.name, true) }?.value ?: return null
        return runCatching { hex(sha1(save.readBytes())) == was }.getOrNull()
    }

    /** For an app that kept its own record before. Does nothing when there is one already. */
    fun startFrom(saves: Map<String, String>) { if (!prefs.contains("cloudManifest$suffix")) write(saves) }

    /** A random id for this install, kept, so that Steam sees one device. */
    internal fun clientId(): Long {
        prefs.getLong("cloudClientId", 0L).takeIf { it != 0L }?.let { return it }
        return (SecureRandom().nextLong() and Long.MAX_VALUE).also { prefs.edit().putLong("cloudClientId", it).apply() }
    }
}

/**
 * A game's saves on Steam Cloud. Per file, compared with the last sync ([record]):
 *  - the same on both sides: nothing to do
 *  - changed on one side only: that one goes to the other side
 *  - changed on both, or never synced and different: a [Clash]. Nothing moves until the player picks a side. Only for
 *    [settings] files the newer one wins without a question.
 *
 * A pick goes for every save that differs: games often keep a list of the slots in one of the files, and a mix of both
 * sides could hide saves. Nothing is ever deleted, and whatever gets replaced is in [backups] first, on both sides.
 */
class SteamCloudSaves(
    private val appId: Int,
    /** What Steam shows as the device. */
    private val machine: String,
    private val dir: File,
    private val record: CloudRecord,
    private val backups: CloudBackups,
    /** False while the game is open: then nothing is written here. Asked again before every write. */
    private val mayWrite: () -> Boolean,
    /** Which files are saves, here and on Steam. */
    private val isSave: (String) -> Boolean = { true },
    private val settings: (String) -> Boolean = { false },
    /** The folder's path on Steam without the root, "www/save". Null: wherever Steam keeps them. */
    private val folder: String? = null,
    /** Where new files go when Steam has none of the game yet, [CloudRule.prefix]. Null: they stay here. */
    private val newFiles: String? = null,
    /** For games that write a name differently here than on a PC. */
    private val localName: (String) -> String = { it },
    private val cloudName: (String) -> String = { it },
    /** False for a save that was never synced and shouldn't be sent by itself, such as one from a test. */
    private val sendNew: (File) -> Boolean = { true },
    private val log: (String) -> Unit = {},
) {
    enum class Side { DEVICE, STEAM }

    /** Saves that changed on both sides. [key] holds their checksums: a pick only counts for the saves the player was shown. */
    data class Clash(val deviceTime: Long, val deviceSaves: List<String>, val steamTime: Long, val steamSaves: List<String>, val key: String)
    class Pick(val side: Side, val clash: Clash)

    class Result(
        val downloaded: List<String>, val uploaded: List<String>,
        /** Newer on Steam, but the game was open or it wasn't a full sync. */
        val waiting: List<String>,
        /** Only here, and not sent: see newFiles and sendNew. */
        val onlyHere: List<String>,
        /** Newer on Steam, but Steam gave no address for it. The next sync tries again. */
        val missing: List<String>,
        val onSteam: Int, val clash: Clash?,
    )

    enum class Act { SAME, UPLOAD, DOWNLOAD, CLASH }
    /** Times in ms, null: not there. */
    class Difference(val name: String, val act: Act, val deviceTime: Long?, val steamTime: Long?)

    /** True when a save here differs from the last sync: worth an upload. Needs no connection. */
    fun changedHere(): Boolean {
        val last = record.saves()
        return files().any { if (it.name in last) hex(sha1(it.readBytes())) != last[it.name] else sendNew(it) }
    }

    /** Only looks, and changes nothing on either side. */
    fun compare(client: SteamClient): List<Difference> = compare(caller(client))

    internal fun compare(call: CloudCall): List<Difference> = State(call).run {
        names.map { n -> Difference(n, acts.getValue(n), local[n]?.lastModified(), remote[n]?.time) }
    }

    /**
     * One sync in a signed-in session. [full] false: only send, for when the game may still be open. [pick] is the
     * player's answer to the clash of an earlier sync. Throws a [CloudException], or what the connection threw.
     */
    fun sync(client: SteamClient, full: Boolean = true, pick: Pick? = null): Result = sync(caller(client), full, pick)

    private class Remote(val path: String, val bare: String, val sha: ByteArray, val time: Long)

    /** Both sides as they are now. */
    private inner class State(call: CloudCall) {
        val last = record.saves()
        val local: Map<String, File> = files().associateBy { it.name }
        val remote: Map<String, Remote>
        val here: Map<String, String> = local.mapValues { hex(sha1(it.value.readBytes())) }
        val steam: Map<String, String>
        val names: List<String>
        val acts: MutableMap<String, Act>

        init {
            remote = list(call, local.keys)
            steam = remote.mapValues { hex(it.value.sha) }
            names = (local.keys + remote.keys).sorted()
            acts = names.associateWith { n ->
                decide(settings(n), last[n], here[n], steam[n], (remote[n]?.time ?: 0L) > (local[n]?.lastModified() ?: 0L))
            }.toMutableMap()
        }
    }

    internal fun sync(call: CloudCall, full: Boolean, pick: Pick? = null): Result {
        dir.mkdirs()
        val s = State(call)
        val m = s.last
        val canWrite = { full && mayWrite() }
        for ((n, a) in s.acts) if (a == Act.SAME) m[n] = s.here.getValue(n)
        record.write(m)

        var picked = false
        if (Act.CLASH in s.acts.values) {
            // Also the saves that changed on one side only: the pick goes for all of them.
            val differ = s.names.filter { !settings(it) && it in s.local && it in s.remote && s.acts[it] != Act.SAME }
            val clash = Clash(
                differ.maxOf { s.local.getValue(it).lastModified() }, s.local.keys.filterNot(settings),
                differ.maxOf { s.remote.getValue(it).time }, s.remote.keys.filterNot(settings),
                differ.joinToString { "$it ${s.here[it]} ${s.steam[it]}" })
            if (pick == null || pick.clash.key != clash.key || !canWrite()) {
                return Result(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), s.remote.size, clash)
            }
            picked = pick.side == Side.DEVICE
            for (n in differ) s.acts[n] = if (picked) Act.UPLOAD else Act.DOWNLOAD
        }

        // New files go where Steam keeps the others.
        val target = s.remote.values.groupingBy { r -> r.path.dropLast(r.path.replace('\\', '/').substringAfterLast('/').length) }
            .eachCount().maxByOrNull { it.value }?.key ?: newFiles
        val (uploads, onlyHere) = s.names.filter { s.acts[it] == Act.UPLOAD }
            .partition { it in s.remote || (target != null && (it in m || sendNew(s.local.getValue(it)))) }
        val wanted = s.names.filter { s.acts[it] == Act.DOWNLOAD }
        val waiting = ArrayList<String>()
        if (!canWrite()) waiting += wanted

        // Everything that can fail without a trace comes first: getting the files, then the backups.
        val incoming = LinkedHashMap<String, ByteArray>()
        val missing = ArrayList<String>()
        for (n in wanted - waiting.toSet()) {
            val data = fetch(call, n, s.remote.getValue(n))
            if (data != null) incoming[n] = data else missing += n
        }
        val replaced = if (picked) s.remote.keys.sorted() else uploads.filter { it in s.remote }
        if (replaced.isNotEmpty()) {
            val copies = replaced.map { n ->
                val r = s.remote.getValue(n)
                val data = incoming[n] ?: (if (s.here[n] == s.steam[n]) s.local.getValue(n).readBytes() else fetch(call, n, r))
                    ?: throw CloudException(CloudProblem.BACKUP_FAILED, "Steam has no address for a save", n)
                SteamCopy(n, data, r.time)
            }
            backup { backups.steam(copies, picked) }
        }
        if (incoming.isNotEmpty() && s.local.isNotEmpty()) backup { backups.device(s.local.values.toList()) }

        val got = ArrayList<String>()
        try {
            for ((n, data) in incoming) {
                // The game was opened meanwhile, or wrote this save after we looked.
                if (!canWrite() || File(dir, n).let { if (it.isFile) hex(sha1(it.readBytes())) else null } != s.here[n]) { waiting += n; continue }
                try { write(File(dir, n), data, s.remote.getValue(n).time) } catch (e: IOException) {
                    throw CloudException(CloudProblem.WRITE_FAILED, e.message ?: "no reason given", n, e)
                }
                m[n] = hex(sha1(data))
                got += n
            }
        } finally { record.write(m) }

        val sent = if (uploads.isEmpty()) emptyList() else upload(call, s, uploads, m) { s.remote[it]?.path ?: (target + cloudName(it)) }
        record.synced()
        return Result(got, sent, waiting, onlyHere, missing, s.remote.size, null)
    }

    private fun backup(make: () -> Unit) = try { make() } catch (e: Exception) {
        throw CloudException(CloudProblem.BACKUP_FAILED, e.message ?: e.javaClass.simpleName, cause = e)
    }

    private fun upload(call: CloudCall, s: State, names: List<String>, m: MutableMap<String, String>, path: (String) -> String): List<String> {
        val batch = call("BeginAppUploadBatch", CloudOut().int(1, appId).text(2, machine).also { q -> names.forEach { q.text(3, path(it)) } }
            .long(5, record.clientId()).long(6, 0).build()).long(1)
        val sent = ArrayList<String>()
        val unsure = HashMap<String, String>()
        try {
            for (n in names) {
                val file = s.local.getValue(n)
                val data = file.readBytes()
                val sha = sha1(data)
                val begin = call("ClientBeginFileUpload", CloudOut().int(1, appId).int(2, data.size).int(3, data.size).bytes(4, sha)
                    .long(5, file.lastModified() / 1000).text(6, path(n)).int(7, -1).flag(10, false).flag(11, false).long(13, batch).build())
                val blocks = begin.parts(2)
                if (begin.flag(1)) continue // asks for encryption, which we said we don't do
                if (blocks.isEmpty()) { unsure[n] = hex(sha); continue }
                val good = blocks.all { put(it, data) }
                val commit = call("ClientCommitFileUpload", CloudOut().flag(1, good).int(2, appId).bytes(3, sha).text(4, path(n)).build())
                if (good && commit.flag(1)) { m[n] = hex(sha); sent += n }
            }
            // Nothing to send: Steam has these bytes already. Believe that only when its list says so.
            if (unsure.isNotEmpty()) {
                val now = list(call, s.local.keys)
                for ((n, sha) in unsure) if (now[n]?.let { hex(it.sha) } == sha) { m[n] = sha; sent += n }
            }
        } finally {
            val all = if (sent.size == names.size) EResult.OK else EResult.Fail
            runCatching { call("CompleteAppUploadBatchBlocking", CloudOut().int(1, appId).long(2, batch).int(3, all.code()).build()) }
                .onFailure { log("closing the upload failed: ${it.message}") }
            record.write(m)
        }
        if (sent.size < names.size) throw CloudException(CloudProblem.UPLOAD_FAILED, "Steam took ${sent.size} of ${names.size}")
        return sent
    }

    private fun files() = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(TMP) && isSave(it.name) } ?: emptyList()

    /** What Steam keeps for the game, by the name it has here. [known]: the names here, which win over a different case. */
    private fun list(call: CloudCall, known: Set<String>): Map<String, Remote> {
        val reply = call("GetAppFileChangelist", CloudOut().int(1, appId).long(2, 0).build()) // 0: everything
        val prefixes = reply.texts(4)
        val out = HashMap<String, Remote>()
        for (f in reply.parts(2)) {
            if (f.long(5) != 0L) continue // deleted
            val path = (if (f.has(7)) prefixes.getOrNull(f.long(7).toInt()).orEmpty() else "") + f.text(1)
            val whole = path.replace('\\', '/')
            val file = whole.substringAfterLast('/').substringAfterLast('%')
            val at = whole.removeSuffix(file).replace(Regex("^%[^%]+%"), "").trim('/')
            if (file.isEmpty() || file == "." || file == ".." || !isSave(file)) continue
            if (folder != null && at.isNotEmpty() && !"/$at".endsWith("/" + folder.trim('/'), true)) continue
            val mine = localName(file)
            val name = if (mine in known) mine else known.firstOrNull { it.equals(mine, true) } ?: mine
            val r = Remote(path, f.text(1), f.bytes(2), f.long(3) * 1000)
            if ((out[name]?.time ?: -1L) < r.time) out[name] = r // twice, in another case: the newer one
        }
        return out
    }

    /** A save's bytes from Steam, checked. Null when Steam gives no address for it. */
    private fun fetch(call: CloudCall, name: String, r: Remote): ByteArray? = try {
        fun ask(path: String) = call("ClientFileDownload", CloudOut().int(1, appId).text(2, path).build()).takeIf { it.text(7).isNotEmpty() }
        // Some games' files are only known without the folder in front.
        val q = ask(r.path) ?: if (r.bare != r.path) runCatching { ask(r.bare) }.getOrNull() else null
        if (q == null) null else {
            if (q.flag(11)) throw IOException("is encrypted")
            val conn = open(q.flag(9), q.text(7), q.text(8), q.parts(10))
            val raw = try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                conn.inputStream.use { it.readBytes() }
            } finally { conn.disconnect() }
            // Steam zips bigger files: then the stored size differs from the real one.
            val data = if (q.long(2) == q.long(3)) raw else ZipInputStream(raw.inputStream()).use { z -> z.nextEntry ?: throw IOException("came empty"); z.readBytes() }
            if (r.sha.isNotEmpty() && !sha1(data).contentEquals(r.sha)) throw IOException("came damaged")
            data
        }
    } catch (e: IOException) {
        throw CloudException(CloudProblem.DOWNLOAD_FAILED, e.message ?: "no reason given", name, e)
    }

    /** Sends one part of a file to where Steam wants it. */
    private fun put(b: CloudIn, data: ByteArray): Boolean {
        val from = b.long(6).toInt()
        val body = if (b.has(8)) b.bytes(8) else data.copyOfRange(from, if (b.has(7)) minOf(from + b.long(7).toInt(), data.size) else data.size)
        val conn = open(b.flag(3), b.text(1), b.text(2), b.parts(5))
        try {
            conn.requestMethod = if (b.long(4) == 3L) "POST" else "PUT"
            conn.doOutput = true
            if (b.parts(5).none { it.text(1).equals("Content-Type", true) }) conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setRequestProperty("User-Agent", "Valve/Steam HTTP Client 1.0")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            return (conn.responseCode in 200..299).also { if (!it) log("a part was refused: HTTP ${conn.responseCode}") }
        } finally { conn.disconnect() }
    }

    private fun open(https: Boolean, host: String, path: String, headers: List<CloudIn>) =
        (URL((if (https) "https://" else "http://") + host + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            for (h in headers) setRequestProperty(h.text(1), h.text(2))
        }

    private fun write(to: File, data: ByteArray, time: Long) {
        val tmp = File(to.path + TMP)
        try {
            tmp.writeBytes(data)
            if (!tmp.renameTo(to)) { // not every storage replaces a file this way
                to.delete()
                if (!tmp.renameTo(to)) throw IOException("couldn't rename")
            }
        } finally { tmp.delete() }
        to.setLastModified(time)
    }

    internal companion object {
        private const val TMP = ".tmp"

        /** By its checksum at the [last] sync, [here] and on [steam]; null = not there. */
        fun decide(settings: Boolean, last: String?, here: String?, steam: String?, steamNewer: Boolean): Act = when {
            here == steam -> Act.SAME
            steam == null -> Act.UPLOAD
            here == null -> Act.DOWNLOAD
            last == steam -> Act.UPLOAD
            last == here -> Act.DOWNLOAD
            settings -> if (steamNewer) Act.DOWNLOAD else Act.UPLOAD
            else -> Act.CLASH
        }

        private fun caller(client: SteamClient): CloudCall {
            val service = client.getHandler(SteamUnifiedMessages::class.java)!!.createService(CloudService::class.java)
            return { method, body ->
                val reply = service.unifiedMessages!!.sendMessage<NoResponse.Builder, NoResponse.Builder>(NoResponse.Builder::class.java,
                    "Cloud.$method#1", NoResponse.newBuilder().mergeFrom(body).build()).toFuture().get(30, TimeUnit.SECONDS)
                if (reply.result != EResult.OK) throw CloudException(CloudProblem.REFUSED, "$method: ${reply.result}")
                CloudIn(reply.body.build().toByteArray())
            }
        }
    }
}

/** One question to Steam Cloud: its name and content, and the answer. */
internal typealias CloudCall = (String, ByteArray) -> CloudIn

private fun sha1(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(b)
private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

/**
 * Hands every answer over as an empty message, whose unknown fields [CloudIn] reads. So the questions don't depend on
 * JavaSteam's own cloud classes. Field numbers: steammessages_cloud.steamclient.proto. Not private: JavaSteam makes it.
 */
internal class CloudService(messages: SteamUnifiedMessages) : UnifiedService(messages) {
    override val serviceName = "Cloud"
    override fun handleResponseMsg(methodName: String, packetMsg: PacketClientMsgProtobuf) =
        postResponseMsg<NoResponse.Builder>(NoResponse::class.java, packetMsg)
    override fun handleNotificationMsg(methodName: String, packetMsg: PacketClientMsgProtobuf) = Unit
}

/** Writes a protobuf message field by field. */
internal class CloudOut {
    private val bytes = ByteArrayOutputStream()
    private val out = CodedOutputStream.newInstance(bytes)
    fun int(n: Int, v: Int) = apply { out.writeUInt32(n, v) }
    fun long(n: Int, v: Long) = apply { out.writeUInt64(n, v) }
    fun flag(n: Int, v: Boolean) = apply { out.writeBool(n, v) }
    fun text(n: Int, v: String) = apply { out.writeString(n, v) }
    fun bytes(n: Int, v: ByteArray) = apply { out.writeByteArray(n, v) }
    fun build(): ByteArray { out.flush(); return bytes.toByteArray() }
}

/** Reads one. */
internal class CloudIn(data: ByteArray) {
    private val fields = HashMap<Int, MutableList<Any>>()

    init {
        val i = CodedInputStream.newInstance(data)
        while (true) {
            val tag = i.readTag()
            if (tag == 0) break
            val v: Any = when (WireFormat.getTagWireType(tag)) {
                WireFormat.WIRETYPE_VARINT -> i.readRawVarint64()
                WireFormat.WIRETYPE_LENGTH_DELIMITED -> i.readByteArray()
                WireFormat.WIRETYPE_FIXED64 -> i.readRawLittleEndian64()
                WireFormat.WIRETYPE_FIXED32 -> i.readRawLittleEndian32().toLong() and 0xFFFFFFFFL
                else -> { i.skipField(tag); continue }
            }
            fields.getOrPut(WireFormat.getTagFieldNumber(tag)) { mutableListOf() } += v
        }
    }

    private fun raw(n: Int) = fields[n]?.filterIsInstance<ByteArray>().orEmpty()
    fun has(n: Int) = n in fields
    fun long(n: Int) = fields[n]?.lastOrNull() as? Long ?: 0L
    fun flag(n: Int) = long(n) != 0L
    fun bytes(n: Int) = raw(n).lastOrNull() ?: ByteArray(0)
    fun text(n: Int) = String(bytes(n), Charsets.UTF_8)
    fun parts(n: Int) = raw(n).map { CloudIn(it) }
    fun texts(n: Int) = raw(n).map { String(it, Charsets.UTF_8) }
}
