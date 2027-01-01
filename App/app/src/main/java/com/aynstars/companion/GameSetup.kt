package com.aynstars.companion

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("asat", Context.MODE_PRIVATE)

    /** The game picked in the launcher (also in [Game.current], for code without a context). */
    var game: Game
        get() = Game.byId(p.getString("game", null)).also { Game.current = it }
        set(v) { p.edit().putString("game", v.id).apply(); Game.current = v }

    /** The picked game's www folder. */
    var gameDir: String?
        get() = dirOf(game)
        set(v) = p.edit().putString(game.dirKey, v).apply()

    fun dirOf(g: Game): String? = p.getString(g.dirKey, null)
}

/**
 * First-run setup: find the player's own `www/` folder of the picked [Game], or copy it out of
 * GameNative's private install (root). Nothing from the game ships with the app.
 *
 * Neither game's files are encrypted (plain JSON data, PNG images), so unlike Omori Dual Space there is
 * no key step.
 */
object GameSetup {
    private const val SHARED = Game.SHARED

    /** Whether [path] is [game]'s www folder. */
    fun isGameDir(path: String?, game: Game = Game.current): Boolean = Game.at(path) == game

    /**
     * Looks for [game]'s www in shared storage: the usual places first, then any folder
     * named "www" up to 4 levels deep (skipping Android/ and hidden folders). Null if none.
     */
    fun findGameDir(game: Game = Game.current): String? {
        listOf(game.copyTarget, "$SHARED/Download/${game.folder}/www", "$SHARED/Games/${game.steamFolder}/www", "$SHARED/${game.steamFolder}/www")
            .firstOrNull { isGameDir(it, game) }?.let { return it }
        val root = File(SHARED)
        var level = listOf(root)
        repeat(4) {
            val next = mutableListOf<File>()
            for (dir in level) {
                val kids = dir.listFiles() ?: continue
                for (k in kids) {
                    if (!k.isDirectory || k.name.startsWith(".") || (dir == root && k.name == "Android")) continue
                    if (k.name == "www" && isGameDir(k.path, game)) return k.path
                    next += k
                }
            }
            level = next
        }
        return null
    }

    // ── Root (only when the player has it) ──────────────────────────────────

    /**
     * Root shell in the device-wide mount namespace (`--mount-master`). Without it Magisk runs
     * the command in this app's own namespace, where Android 11+ hides other apps' /data/data
     * folders (found in Omori Dual Space, 2026-12-02).
     */
    private fun suCommand(cmd: String) = ProcessBuilder("su", "--mount-master", "-c", cmd)

    private fun su(cmd: String, timeoutSec: Long = 10): Pair<Int, ByteArray>? = try {
        val p = suCommand(cmd).redirectErrorStream(false).start()
        val out = p.inputStream.readBytes()
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroy(); null } else p.exitValue() to out
    } catch (e: Exception) {
        null
    }

    /** True when `su` works (asks the root manager the first time). */
    fun hasRoot(): Boolean = su("id", 15)?.let { (code, out) -> code == 0 && String(out).contains("uid=0") } == true

    /** GameNative has the game installed (root). */
    fun gameNativeHasGame(game: Game): Boolean = su("test -f '${game.gameNativeWww}/data/System.json' && echo yes", 20)
        ?.let { String(it.second).contains("yes") } == true

    private fun sizeKb(path: String): Long =
        su("du -sk '$path' 2>/dev/null")?.let { String(it.second).trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() } ?: 0L

    /**
     * Copies GameNative's www to [Game.copyTarget] (root), never over an existing folder: copy into a
     * temporary folder, give it shared storage's owner/group/permissions (media_rw,
     * group-writable), then rename. [onProgress] gets 0..1. Null when done, else a short reason.
     */
    fun copyFromGameNative(game: Game, onProgress: (Float) -> Unit): String? {
        val from = game.gameNativeWww
        val to = game.copyTargetRaw
        if (File(game.copyTarget).exists()) return "There is already a folder at ${game.copyTarget}."
        val total = sizeKb(from).coerceAtLeast(1)
        val tmp = "$to.copying"
        val cmd = "rm -rf '$tmp' && mkdir -p '${File(to).parent}' && cp -r '$from' '$tmp' && " +
            "chown -R 1023:1023 '$tmp' && find '$tmp' -type d -exec chmod 2770 {} + && find '$tmp' -type f -exec chmod 660 {} + && " +
            "mv '$tmp' '$to' && echo done"
        val p = try { suCommand(cmd).start() } catch (e: Exception) { return "Root isn't available." }
        while (p.isAlive) {
            onProgress((sizeKb(tmp).toFloat() / total).coerceIn(0f, 0.99f))
            Thread.sleep(600)
        }
        val out = p.inputStream.bufferedReader().readText()
        onProgress(1f)
        return if (out.contains("done") && isGameDir(game.copyTarget, game)) null else "The copy didn't finish."
    }
}
