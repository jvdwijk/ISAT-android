package com.aynstars.companion

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In Stars and Time's achievement list for our Achievements screen (asat-parts 4a). Port of Omori
 * Dual Space's. Names, descriptions, hidden flags and icon names come from Steam's own schema,
 * cached by [SteamAccount] in the app's private storage (nothing ships with the app). Unlock
 * state = Steam's unlock times + what the game unlocked in this app (www/save/nwcompat.json).
 * Before the first Steam sign-in: nwcompat's list (names + descriptions, 11 of 43 icons, no
 * hidden flags, so every locked one counts as hidden: spoiler-safe).
 */
object AchievementList {
    private const val CDN = "https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/1677310/"
    private val ICON_NAME = Regex("""[0-9a-f]{40}\.jpg""")
    @Volatile var filesDir: File? = null
    @Volatile var assets: android.content.res.AssetManager? = null

    /** Achievement ids the game unlocked in this app (nwcompat.json → achievements[id] = true). */
    fun localAchievements(gameDir: String): List<String> = if (Game.at(gameDir)?.steamExtras == false) emptyList() else try {
        val o = JSONObject(File(gameDir, "save/nwcompat.json").readText())
        val a = o.optJSONObject("achievements") ?: JSONObject()
        a.keys().asSequence().filter { a.optBoolean(it) }.sorted().toList()
    } catch (e: Exception) {
        emptyList()
    }

    fun json(gameDir: String): String {
        val local = localAchievements(gameDir).toSet()
        val out = JSONObject().put("signedIn", SteamAccount.signedIn)
        val list = JSONArray()
        val cache = filesDir?.let { File(it, "steam_achievements.json") }?.takeIf { it.isFile }
        if (cache != null) runCatching {
            val o = JSONObject(cache.readText())
            val stats = o.getJSONObject("schema").optJSONObject("stats") ?: JSONObject()
            val unlocks = o.optJSONObject("unlocks") ?: JSONObject()
            for (sid in stats.keys().asSequence().sortedBy { it.toIntOrNull() ?: 0 }) {
                val bits = stats.optJSONObject(sid)?.optJSONObject("bits") ?: continue
                for (b in bits.keys().asSequence().sortedBy { it.toIntOrNull() ?: 0 }) {
                    val bit = bits.optJSONObject(b) ?: continue
                    val id = bit.optString("name")
                    if (id.isEmpty()) continue
                    val d = bit.optJSONObject("display") ?: JSONObject()
                    fun text(k: String) = d.optJSONObject(k)?.let { it.optString("english") } ?: d.optString(k)
                    list.put(JSONObject()
                        .put("id", id)
                        .put("name", text("name"))
                        .put("desc", text("desc"))
                        .put("hidden", d.optString("hidden") == "1")
                        .put("icon", d.optString("icon"))
                        .put("iconGray", d.optString("icon_gray"))
                        .put("steamAt", unlocks.optJSONObject(sid)?.optLong(b, 0L) ?: 0L)
                        .put("here", id in local))
                }
            }
            out.put("cachedAt", o.optLong("time"))
        }
        if (list.length() == 0) {
            val known = HashSet<String>()
            for (n in nwcompatList()) {
                known += n.id
                list.put(JSONObject().put("id", n.id).put("name", n.name).put("desc", n.desc)
                    .put("hidden", true).put("icon", n.icon).put("iconGray", "").put("steamAt", 0L).put("here", n.id in local))
            }
            for (id in local.sorted()) if (id !in known) list.put(JSONObject().put("id", id).put("name", id).put("desc", "").put("hidden", false).put("icon", "").put("iconGray", "").put("here", true).put("steamAt", 0L))
            out.put("offline", true)
        }
        // Unlocked first, then locked (Omori Dual Space's order); game order within each group.
        val items = List(list.length()) { list.getJSONObject(it) }
        val sorted = items.sortedBy { if (it.optLong("steamAt") > 0 || it.optBoolean("here")) 0 else 1 }
        return out.put("list", JSONArray(sorted)).toString()
    }

    /** Ids unlocked on the Steam account (from the cached list): those re-unlock quietly. */
    fun ownedOnSteam(): Set<String> {
        val cache = filesDir?.let { File(it, "steam_achievements.json") }?.takeIf { it.isFile } ?: return emptySet()
        return runCatching {
            val o = JSONObject(cache.readText())
            val stats = o.getJSONObject("schema").optJSONObject("stats") ?: return emptySet()
            val unlocks = o.optJSONObject("unlocks") ?: return emptySet()
            val owned = HashSet<String>()
            for (sid in unlocks.keys()) {
                val u = unlocks.optJSONObject(sid) ?: continue
                val bits = stats.optJSONObject(sid)?.optJSONObject("bits") ?: continue
                for (b in u.keys()) bits.optJSONObject(b)?.optString("name")?.takeIf { it.isNotEmpty() }?.let { owned += it }
            }
            owned
        }.getOrDefault(emptySet())
    }

    private class NwItem(val id: String, val name: String, val desc: String, val icon: String)
    private var nwCache: List<NwItem>? = null

    /** ISAT's entries in nwcompat's achievements.js (MIT, copied in as asat/nwcompat-achievements.js). */
    private fun nwcompatList(): List<NwItem> {
        nwCache?.let { return it }
        val text = runCatching { assets?.open("asat/nwcompat-achievements.js")?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull() ?: return emptyList()
        val block = text.substringAfter("instarsandtime:", "").let { b ->
            Regex("""\n {4}["']?\w+["']?: \{""").find(b)?.let { b.substring(0, it.range.first) } ?: b
        }
        // name/description in "..." or '...'; img a Steam icon (…/<sha1>.jpg) or a placeholder.
        // A key starting with a digit is quoted in the file ("1000…": {), so quotes are optional.
        val item = Regex("""["']?(\w+)["']?: \{\s*name: (["'])((?:(?!\2)[^\\]|\\.)*)\2,\s*description: (["'])((?:(?!\4)[^\\]|\\.)*)\4,\s*img: "([^"]*)"""")
        val unescape = { s: String -> s.replace("\\\"", "\"").replace("\\'", "'").replace("\\\\", "\\") }
        val out = item.findAll(block).map { m ->
            val icon = ICON_NAME.find(m.groupValues[6])?.value ?: ""
            NwItem(m.groupValues[1], unescape(m.groupValues[3]), unescape(m.groupValues[5]), icon)
        }.toList()
        nwCache = out
        return out
    }

    /**
     * An achievement icon from the on-device cache, fetched once from Steam's public image
     * server (the WebView can't draw cross-site images into the game's canvas). Null if unknown.
     */
    fun icon(name: String): File? {
        if (!ICON_NAME.matches(name)) return null
        val dir = File(filesDir ?: return null, "ach_icons").apply { mkdirs() }
        val f = File(dir, name)
        if (f.isFile && f.length() > 0) return f
        synchronized(iconLocks.getOrPut(name) { Any() }) {
            if (f.isFile && f.length() > 0) return f
            var c: HttpURLConnection? = null
            var tmp: File? = null
            return try {
                c = URL(CDN + name).openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 8000
                if (c.responseCode != 200) return null
                val expected = c.contentLengthLong
                tmp = File.createTempFile(name, ".part", dir)
                c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (tmp.length() == 0L || (expected > 0 && tmp.length() != expected)) return null
                if (tmp.renameTo(f)) f else null
            } catch (e: Exception) {
                null
            } finally {
                c?.disconnect()
                tmp?.takeIf { it.exists() }?.delete()
            }
        }
    }

    private val iconLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()
}
