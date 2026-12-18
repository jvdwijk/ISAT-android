package com.aynstars.companion

import android.content.Context
import android.util.Log
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Optional game mods (PLAN "Mods", player 2026-12-18). One folder per mod, unzipped as
 * downloaded: `InStarsAndTime/mods/<name>/www/…`, next to the game's own `www`, which is never
 * changed, so with every mod OFF it is exactly the original game.
 *
 * ON mods are layered over the game ([ModLayer]): a file the game reads comes from the first ON
 * mod that has it, otherwise from the game. Writes (saves, config) always go to the game folder.
 * The app never ships mod files; the player downloads them.
 */
object Mods {
    data class Mod(val name: String, val www: File, val known: Known?, val on: Boolean)

    /** A mod this app knows and adjusts to. Recognised by its plugin-list file. */
    enum class Known(val title: String, val listFile: String, val what: String, val source: String) {
        /** Nexus "16x9 Widescreen" by Sobek061 (mod 19): the whole game at 1120×630. */
        WIDESCREEN(
            "16:9 Widescreen",
            "Lev_Wide16x9.json",
            "A wide 16:9 picture: maps, the title and story pictures fill the screen; menus, battles and the save screen stay 4:3 in the middle. The side-bar clock is hidden.",
            "16x9 Widescreen by Sobek061 · Nexus Mods",
        ),
    }

    private const val PREF = "modsOn"

    fun modsDir(gameDir: String) = File(File(gameDir).parentFile, "mods")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("asat", Context.MODE_PRIVATE)

    fun list(ctx: Context, gameDir: String): List<Mod> {
        val on = prefs(ctx).getStringSet(PREF, emptySet()).orEmpty()
        return modsDir(gameDir).listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") && File(it, "www").isDirectory }
            .sortedBy { it.name.lowercase() }
            .map { d ->
                val www = File(d, "www")
                val known = Known.values().firstOrNull { File(www, "js/plugins/${it.listFile}").isFile }
                Mod(d.name, www, known, d.name in on)
            }
    }

    fun setOn(ctx: Context, name: String, on: Boolean) {
        val now = prefs(ctx).getStringSet(PREF, emptySet()).orEmpty().toMutableSet()
        if (on) now += name else now -= name
        prefs(ctx).edit().putStringSet(PREF, now).apply()
    }
}

/**
 * The ON mods of one game session (read once at start; changes apply at the next start).
 * Exposed to JS as `window.asatMods` for the loader (assets/asat-mods.js).
 */
class ModLayer(ctx: Context, private val gameDir: String) {
    val mods: List<Mods.Mod> = Mods.list(ctx, gameDir).filter { it.on }
    private val game = File(gameDir).canonicalFile

    /** The widescreen mod is ON: no room for the side-bar clock, and similar adjustments. */
    val wide = mods.any { it.known == Mods.Known.WIDESCREEN }

    init {
        if (mods.isNotEmpty()) Log.i(TAG, "mods on: " + mods.joinToString { it.name })
    }

    /**
     * The ON mod's copy of a game file ("img/pictures/x.png" or an absolute path inside the
     * game folder), or null to use the game's own. Never the startup files: a mod's `main.js`
     * is replaced by our loader (theirs needs NW.js paths nwcompat doesn't have).
     */
    fun find(path: String): File? {
        if (mods.isEmpty()) return null
        val rel = relative(path) ?: return null
        if (rel.isEmpty() || rel.contains("..") || rel.lowercase() in NEVER) return null
        for (m in mods) {
            val f = File(m.www, rel)
            if (f.isFile) return f
        }
        return null
    }

    /** Extra names a mod adds to a game folder (for fs.readdir). */
    fun extraNames(path: String): List<String> {
        val rel = relative(path) ?: return emptyList()
        if (rel.contains("..")) return emptyList()
        return mods.flatMap { File(it.www, rel).list()?.toList().orEmpty() }
    }

    private fun relative(path: String): String? {
        val f = File(path)
        if (!f.isAbsolute) return path.trimStart('/').replace('\\', '/')
        val p = runCatching { f.canonicalPath }.getOrNull() ?: return null
        return if (p.startsWith(game.path + "/")) p.removePrefix(game.path + "/") else null
    }

    /**
     * For asat-mods.js: each ON mod's plugins, from every plugin-list file (the .json files in `js/plugins`,
     * a JSON array of {name, status, description, parameters}) — what a mod's own main.js adds to
     * the game's plugin list. Only names whose .js the mod really has; others are left out.
     */
    @JavascriptInterface
    fun loaderJson(): String {
        val out = JSONArray()
        for (m in mods) {
            val plugins = JSONArray()
            val dir = File(m.www, "js/plugins")
            for (list in dir.listFiles { f -> f.name.endsWith(".json", ignoreCase = true) }.orEmpty().sortedBy { it.name }) {
                val arr = runCatching { JSONArray(list.readText()) }.getOrNull()
                if (arr == null) {
                    Log.w(TAG, "${m.name}: ${list.name} is not a plugin list")
                    continue
                }
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val name = p.optString("name")
                    if (!NAME.matches(name) || !File(dir, "$name.js").isFile) {
                        Log.w(TAG, "${m.name}: skipped plugin '$name' (no $name.js)")
                        continue
                    }
                    plugins.put(p)
                }
            }
            out.put(JSONObject().put("name", m.name).put("known", m.known?.name ?: JSONObject.NULL).put("plugins", plugins))
        }
        return JSONObject().put("mods", out).put("wide", wide).toString()
    }

    companion object {
        private const val TAG = "ASAT-mods"
        private val NAME = Regex("^[A-Za-z0-9_]+$")
        private val NEVER = setOf("index.html", "js/main.js", "js/plugins.js")
    }
}
