package com.aynstars.companion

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
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Steam Cloud saves (PLAN: Steam Cloud saves). In Stars and Time's cloud rules (Steam app info,
 * "ufs"): root gameinstall, path www/save, pattern *, 50 files / 10 MB. So a PC's or GameNative's
 * Steam keeps the files of www/save as "%GameInstall%www/save/<name>", the same folder this app
 * plays from.
 *
 * Per file, compared with the state at the last sync (its SHA-1 then, kept in prefs):
 *  - same on both sides → nothing to do
 *  - only changed here → upload; only changed on Steam → download
 *  - changed on both (or never synced) → a [Clash]: nothing is sent or fetched until the player
 *    picks a side in the launcher (standard 5a, 2027-01-01). Only for the settings file
 *    ([SETTINGS]) the newer one wins without asking.
 * The pick goes for every save that differs, not per file: global.rpgsave lists the slots, so a mix
 * of both sides could hide saves. The side not picked is backed up first (Steam's as from-steam_<date>).
 * Before anything is downloaded the save folder is copied to save-backups/before-cloud_<date>.
 * Nothing is ever deleted, on either side. Downloads are never written while the game is open:
 * then (and in [full] = false runs, from the game itself) only uploads happen.
 *
 * Written for JavaSteam 1.5.0, which had no Cloud service classes, so the six calls are encoded by
 * hand (field numbers from steammessages_cloud.steamclient.proto) and carried inside the empty
 * NoResponse message, whose unknown fields protobuf passes through untouched. Kept that way on
 * 1.8.0 (only the sending changed): the sync logic stays exactly as tested.
 */
object SaveCloud {
    private val APP_ID = Game.ISAT.appId // the only one with Steam Cloud
    private const val PREFIX = "%GameInstall%www/save/"
    private const val MACHINE = "Ayn Stars And Time"
    /** Our own file next to the saves (nwcompat's achievement store), not part of the game. */
    private val SKIP = setOf("nwcompat.json")
    /** The game's options (volume and such): no progress in it, so never worth a question. */
    private const val SETTINGS = "config.rpgsave"
    private val SLOT = Regex("""file\d+\.rpgsave""")

    enum class Side { DEVICE, STEAM }

    /**
     * Saves changed here and on Steam since the last sync. [key] holds both sides' checksums: a
     * pick only counts for the saves the player was shown.
     */
    data class Clash(val deviceTime: Long, val deviceSlots: Int, val steamTime: Long, val steamSlots: Int, val key: String)

    class Pick(val side: Side, val clash: Clash)
    class Result(val note: String?, val clash: Clash? = null)

    internal enum class Act { SAME, UPLOAD, DOWNLOAD, CLASH }

    /** What to do with one file, by its checksum at the [last] sync, [here] and on [steam] (null = not there). */
    internal fun decide(name: String, last: String?, here: String?, steam: String?, steamNewer: Boolean): Act = when {
        here == steam -> Act.SAME
        steam == null -> Act.UPLOAD
        here == null -> Act.DOWNLOAD
        last == steam -> Act.UPLOAD
        last == here -> Act.DOWNLOAD
        name == SETTINGS -> if (steamNewer) Act.DOWNLOAD else Act.UPLOAD
        else -> Act.CLASH
    }

    /**
     * JavaSteam 1.8.0 hands each reply to the service registered under its name ("Cloud"), which
     * must post it. Every reply is read as NoResponse, so its fields stay unknown fields for [Msg].
     * Not private: createService builds it by reflection.
     */
    internal class Cloud(um: SteamUnifiedMessages) : UnifiedService(um) {
        override val serviceName = "Cloud"
        override fun handleResponseMsg(methodName: String, packetMsg: PacketClientMsgProtobuf) =
            postResponseMsg<NoResponse.Builder>(NoResponse::class.java, packetMsg)
        override fun handleNotificationMsg(methodName: String, packetMsg: PacketClientMsgProtobuf) = Unit
    }

    // ---- protobuf by hand ----

    internal class Pb {
        private val bos = ByteArrayOutputStream()
        private val out = CodedOutputStream.newInstance(bos)
        fun u32(n: Int, v: Int) = apply { out.writeUInt32(n, v) }
        fun u64(n: Int, v: Long) = apply { out.writeUInt64(n, v) }
        fun bool(n: Int, v: Boolean) = apply { out.writeBool(n, v) }
        fun str(n: Int, v: String) = apply { out.writeString(n, v) }
        fun bytes(n: Int, v: ByteArray) = apply { out.writeByteArray(n, v) }
        fun build(): ByteArray { out.flush(); return bos.toByteArray() }
    }

    internal class Msg(data: ByteArray) {
        private val f = HashMap<Int, MutableList<Any>>()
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
                f.getOrPut(WireFormat.getTagFieldNumber(tag)) { mutableListOf() } += v
            }
        }
        fun has(n: Int) = f.containsKey(n)
        fun long(n: Int) = f[n]?.lastOrNull() as? Long ?: 0L
        fun bool(n: Int) = long(n) != 0L
        fun bytes(n: Int) = f[n]?.lastOrNull() as? ByteArray ?: ByteArray(0)
        fun str(n: Int) = String(bytes(n), Charsets.UTF_8)
        fun msgs(n: Int) = f[n]?.filterIsInstance<ByteArray>()?.map { Msg(it) } ?: emptyList()
        fun strs(n: Int) = f[n]?.filterIsInstance<ByteArray>()?.map { String(it, Charsets.UTF_8) } ?: emptyList()
    }

    private fun send(cloud: Cloud, method: String, body: ByteArray): Msg {
        val job = cloud.unifiedMessages!!.sendMessage<NoResponse.Builder, NoResponse.Builder>(
            NoResponse.Builder::class.java, "Cloud.$method#1", NoResponse.newBuilder().mergeFrom(body).build())
        val resp = job.toFuture().get(30, TimeUnit.SECONDS)
        if (resp.result != EResult.OK) throw IOException("Steam Cloud refused $method (${resp.result}).")
        return Msg(resp.body.build().toByteArray())
    }

    // ---- state of the last sync ----

    private fun manifest(prefs: SharedPreferences): MutableMap<String, String> {
        val o = runCatching { JSONObject(prefs.getString("cloudManifest", "{}")!!) }.getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
    }

    private fun saveManifest(prefs: SharedPreferences, m: Map<String, String>) {
        prefs.edit().putString("cloudManifest", JSONObject(m).toString()).apply()
    }

    private fun sha1(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(b)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun localFiles(saveDir: File) = saveDir.listFiles()
        ?.filter { it.isFile && it.name !in SKIP && !it.name.endsWith(".tmp") } ?: emptyList()

    /** True when a save here differs from the last sync (cheap, no network): worth an upload. */
    fun localChanged(saveDir: File, prefs: SharedPreferences): Boolean {
        val m = manifest(prefs)
        return localFiles(saveDir).any { m[it.name] != hex(sha1(it.readBytes())) }
    }

    private class Remote(val path: String, val sha: ByteArray, val time: Long, val size: Int)

    /** One file's bytes from Steam, checked. Null when Steam gives no address for it. */
    private fun fetch(call: (String, ByteArray) -> Msg, name: String, r: Remote): ByteArray? {
        val d = call("ClientFileDownload", Pb().u32(1, APP_ID).str(2, r.path).build())
        val host = d.str(7)
        if (host.isEmpty()) return null
        val conn = URL((if (d.bool(9)) "https://" else "http://") + host + d.str(8)).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000; conn.readTimeout = 30_000
        for (h in d.msgs(10)) conn.setRequestProperty(h.str(1), h.str(2))
        if (conn.responseCode !in 200..299) throw IOException("Download of $name failed (HTTP ${conn.responseCode}).")
        val raw = conn.inputStream.use { it.readBytes() }
        val data = if (d.long(2) != d.long(3)) {
            ZipInputStream(raw.inputStream()).use { z -> z.nextEntry ?: throw IOException("$name came empty."); z.readBytes() }
        } else raw
        if (r.sha.isNotEmpty() && !sha1(data).contentEquals(r.sha)) throw IOException("$name came damaged (checksum).")
        return data
    }

    /** Runs one sync on a signed-in [client]; [pick] = the player's answer to a clash. Throws with a reason on failure. */
    fun run(client: SteamClient, saveDir: File, prefs: SharedPreferences, full: Boolean, pick: Pick? = null): Result {
        val cloud = (client.getHandler(SteamUnifiedMessages::class.java) ?: throw IOException("No Steam service handler."))
            .createService(Cloud::class.java)
        return sync({ method, body -> send(cloud, method, body) }, saveDir, prefs, full, pick)
    }

    /** The sync itself; [call] does one Steam Cloud call (unit tests put their own Steam behind it). */
    internal fun sync(call: (String, ByteArray) -> Msg, saveDir: File, prefs: SharedPreferences, full: Boolean, pick: Pick? = null): Result {
        saveDir.mkdirs()

        // Everything Steam keeps for the game (synced_change_number 0 = the full list).
        val list = call("GetAppFileChangelist", Pb().u32(1, APP_ID).u64(2, 0).build())
        val prefixes = list.strs(4)
        val remote = HashMap<String, Remote>()
        for (f in list.msgs(2)) {
            if (f.long(5) != 0L) continue // forgotten / deleted
            val path = (if (f.has(7)) prefixes.getOrNull(f.long(7).toInt()) ?: "" else "") + f.str(1)
            val norm = path.replace('\\', '/')
            val name = norm.substringAfterLast('/')
            // Only the save folder's own files (pattern * isn't recursive).
            val dir = norm.removeSuffix(name).replace(Regex("^%[^%]+%"), "").lowercase()
            if (name.isEmpty() || name in SKIP || (dir.isNotEmpty() && !dir.endsWith("www/save/"))) continue
            remote[name] = Remote(path, f.bytes(2), f.long(3), f.long(4).toInt())
        }
        // New files go where the cloud's other saves are (or Steam's rule path if there are none).
        val template = remote.values.firstOrNull()?.path?.let { it.removeSuffix(it.replace('\\', '/').substringAfterLast('/')) } ?: PREFIX

        val m = manifest(prefs)
        val local = localFiles(saveDir).associateBy { it.name }
        val downloads = ArrayList<String>()
        val uploads = ArrayList<String>()
        var waiting = 0
        val canWrite = { full && !GameActivity.resumable }
        val names = (local.keys + remote.keys).toSortedSet()
        val here = local.mapValues { hex(sha1(it.value.readBytes())) }
        val steam = remote.mapValues { hex(it.value.sha) }
        val acts = names.associateWith { n ->
            decide(n, m[n], here[n], steam[n], (remote[n]?.time ?: 0L) * 1000 > (local[n]?.lastModified() ?: 0L))
        }.toMutableMap()
        for ((n, a) in acts) if (a == Act.SAME) m[n] = here.getValue(n)

        if (Act.CLASH in acts.values) {
            // Every save that differs, also those changed on one side only: the pick goes for them all.
            val differ = names.filter { it != SETTINGS && it in local && it in remote && acts[it] != Act.SAME }
            val clash = Clash(
                deviceTime = differ.maxOf { local.getValue(it).lastModified() },
                deviceSlots = local.keys.count { SLOT.matches(it) },
                steamTime = differ.maxOf { remote.getValue(it).time * 1000 },
                steamSlots = remote.keys.count { SLOT.matches(it) },
                key = differ.joinToString { "$it ${here[it]} ${steam[it]}" },
            )
            // No pick yet, saves changed since the question, or a game is open: ask (again).
            if (pick == null || pick.clash.key != clash.key || !canWrite()) {
                saveManifest(prefs, m)
                return Result(null, clash)
            }
            if (pick.side == Side.DEVICE) {
                // All of Steam's saves, so that restoring this backup gives Steam's state back.
                val theirs = remote.mapValues { (n, r) ->
                    if (here[n] == steam[n]) local.getValue(n).readBytes()
                    else fetch(call, n, r) ?: throw IOException("Steam didn't give $n, so its saves couldn't be backed up.")
                }
                SaveBackup.keepSteams(theirs, Game.ISAT)?.let { throw IOException("Backup of Steam's saves failed: $it") }
            }
            for (n in differ) acts[n] = if (pick.side == Side.DEVICE) Act.UPLOAD else Act.DOWNLOAD
        }
        for ((n, a) in acts) when (a) {
            Act.UPLOAD -> uploads += n
            Act.DOWNLOAD -> if (canWrite()) downloads += n else waiting++
            else -> {}
        }

        if (downloads.isNotEmpty() && local.isNotEmpty()) {
            SaveBackup.safetyCopy(saveDir, "before-cloud_", Game.ISAT)?.let { throw IOException("Backup before download failed: $it") }
        }
        var got = 0
        for (name in downloads) {
            if (GameActivity.resumable) { waiting++; continue } // game opened meanwhile
            val r = remote.getValue(name)
            val data = fetch(call, name, r) ?: continue
            val tmp = File(saveDir, "$name.tmp")
            tmp.writeBytes(data)
            val out = File(saveDir, name)
            if (!tmp.renameTo(out)) { out.delete(); if (!tmp.renameTo(out)) throw IOException("Couldn't write $name.") }
            out.setLastModified(r.time * 1000)
            m[name] = hex(r.sha.takeIf { it.isNotEmpty() } ?: sha1(data))
            got++
        }
        saveManifest(prefs, m)

        var sent = 0
        if (uploads.isNotEmpty()) {
            val paths = uploads.associateWith { remote[it]?.path ?: (template + it) }
            val batch = call("BeginAppUploadBatch", Pb().u32(1, APP_ID).str(2, MACHINE).also { pb ->
                paths.values.forEach { pb.str(3, it) }
            }.u64(5, clientId(prefs)).u64(6, 0).build())
            val batchId = batch.long(1)
            var ok = true
            try {
                for (name in uploads) {
                    val file = local.getValue(name)
                    val data = file.readBytes()
                    val sha = sha1(data)
                    val path = paths.getValue(name)
                    val begin = call("ClientBeginFileUpload", Pb().u32(1, APP_ID).u32(2, data.size).u32(3, data.size)
                        .bytes(4, sha).u64(5, file.lastModified() / 1000).str(6, path).u32(7, -1)
                        .bool(10, false).bool(11, false).u64(13, batchId).build())
                    val blocks = begin.msgs(2)
                    if (blocks.isNotEmpty()) {
                        var good = true
                        for (b in blocks) good = good && putBlock(b, data)
                        val commit = call("ClientCommitFileUpload", Pb().bool(1, good).u32(2, APP_ID).bytes(3, sha).str(4, path).build())
                        if (!good || !commit.bool(1)) { ok = false; continue }
                    } // no blocks: Steam already has these exact bytes
                    m[name] = hex(sha)
                    sent++
                }
            } catch (e: Exception) {
                ok = false
                throw e
            } finally {
                runCatching {
                    call("CompleteAppUploadBatchBlocking", Pb().u32(1, APP_ID).u64(2, batchId).u32(3, if (ok) EResult.OK.code() else EResult.Fail.code()).build())
                }
                saveManifest(prefs, m)
            }
            if (!ok) throw IOException("Steam Cloud took $sent of ${uploads.size} files.")
        }
        prefs.edit().putLong("cloudAt", System.currentTimeMillis()).apply()

        // "files", not "saves": the save folder also holds settings (config) and the game's own extra data.
        fun files(n: Int) = if (n == 1) "1 file" else "$n files"
        val parts = ArrayList<String>()
        if (got > 0) parts += "got ${files(got)} from Steam Cloud"
        if (sent > 0) parts += "sent ${files(sent)} to Steam Cloud"
        if (waiting > 0) parts += "${files(waiting)} newer on Steam (they come in on the setup screen, with the game closed)"
        return Result(if (parts.isEmpty()) "Save folder matches Steam Cloud (${files(remote.size)} there)."
        else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + ".")
    }

    /** One upload block: an HTTP PUT of the requested slice (or the body Steam gave). */
    private fun putBlock(b: Msg, data: ByteArray): Boolean {
        val conn = URL((if (b.bool(3)) "https://" else "http://") + b.str(1) + b.str(2)).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000; conn.readTimeout = 30_000
        conn.requestMethod = "PUT"
        conn.doOutput = true
        var type = false
        for (h in b.msgs(5)) { conn.setRequestProperty(h.str(1), h.str(2)); if (h.str(1).equals("Content-Type", true)) type = true }
        if (!type) conn.setRequestProperty("Content-Type", "application/octet-stream")
        conn.setRequestProperty("User-Agent", "Valve/Steam HTTP Client 1.0")
        val body = if (b.has(8)) b.bytes(8) else {
            val off = b.long(6).toInt()
            val len = if (b.has(7)) b.long(7).toInt() else data.size - off
            data.copyOfRange(off, (off + len).coerceAtMost(data.size))
        }
        conn.setFixedLengthStreamingMode(body.size)
        conn.outputStream.use { it.write(body) }
        return conn.responseCode in 200..299
    }

    /** A random id for this install, kept, so Steam sees uploads from one client. */
    private fun clientId(prefs: SharedPreferences): Long {
        prefs.getLong("cloudClientId", 0L).takeIf { it != 0L }?.let { return it }
        val id = java.security.SecureRandom().nextLong() and Long.MAX_VALUE
        prefs.edit().putLong("cloudClientId", id).apply()
        return id
    }
}
