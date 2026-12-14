package com.aynstars.companion

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("asat", Context.MODE_PRIVATE)

    var gameDir: String?
        get() = p.getString("gameDir", null)
        set(v) = p.edit().putString("gameDir", v).apply()
}

/**
 * First-run setup: find the player's own In Stars and Time `www/` folder, or copy it out of
 * GameNative's private install (root). Nothing from the game ships with the app.
 *
 * ISAT's files are not encrypted (plain JSON data, PNG images), so unlike Omori Dual Space there is
 * no key step.
 */
object GameSetup {
    private const val SHARED = "/storage/emulated/0"
    /** Where the app copies the game to; also the first place it looks. */
    const val COPY_TARGET = "$SHARED/InStarsAndTime/www"
    /** Same folder seen from root (the storage below the shared-storage view). */
    private const val COPY_TARGET_RAW = "/data/media/0/InStarsAndTime/www"
    /** GameNative's Steam install (seen on the player's Thor, 2026-12-06). */
    const val GAMENATIVE_WWW = "/data/data/app.gamenative/Steam/steamapps/common/In Stars And Time/www"

    /** ISAT's www folder: index.html titled "IN STARS AND TIME …" + data/System.json. */
    fun isGameDir(path: String?): Boolean {
        if (path == null) return false
        val index = File(path, "index.html")
        if (!index.isFile || !File(path, "data/System.json").isFile) return false
        return runCatching { index.readText().contains("in stars and time", ignoreCase = true) }.getOrDefault(false)
    }

    /**
     * Looks for the game's www in shared storage: the usual places first, then any folder
     * named "www" up to 4 levels deep (skipping Android/ and hidden folders). Null if none.
     */
    fun findGameDir(): String? {
        listOf(COPY_TARGET, "$SHARED/Download/InStarsAndTime/www", "$SHARED/Games/In Stars And Time/www", "$SHARED/In Stars And Time/www")
            .firstOrNull(::isGameDir)?.let { return it }
        val root = File(SHARED)
        var level = listOf(root)
        repeat(4) {
            val next = mutableListOf<File>()
            for (dir in level) {
                val kids = dir.listFiles() ?: continue
                for (k in kids) {
                    if (!k.isDirectory || k.name.startsWith(".") || (dir == root && k.name == "Android")) continue
                    if (k.name == "www" && isGameDir(k.path)) return k.path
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
    fun gameNativeHasGame(): Boolean = su("test -f '$GAMENATIVE_WWW/data/System.json' && echo yes", 20)
        ?.let { String(it.second).contains("yes") } == true

    private fun sizeKb(path: String): Long =
        su("du -sk '$path' 2>/dev/null")?.let { String(it.second).trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() } ?: 0L

    /**
     * Copies GameNative's www to [COPY_TARGET] (root), never over an existing folder: copy into a
     * temporary folder, give it shared storage's owner/group/permissions (media_rw,
     * group-writable), then rename. [onProgress] gets 0..1. Null when done, else a short reason.
     */
    fun copyFromGameNative(onProgress: (Float) -> Unit): String? {
        if (File(COPY_TARGET).exists()) return "There is already a folder at $COPY_TARGET."
        val total = sizeKb(GAMENATIVE_WWW).coerceAtLeast(1)
        val tmp = "$COPY_TARGET_RAW.copying"
        val cmd = "rm -rf '$tmp' && mkdir -p '${File(COPY_TARGET_RAW).parent}' && cp -r '$GAMENATIVE_WWW' '$tmp' && " +
            "chown -R 1023:1023 '$tmp' && find '$tmp' -type d -exec chmod 2770 {} + && find '$tmp' -type f -exec chmod 660 {} + && " +
            "mv '$tmp' '$COPY_TARGET_RAW' && echo done"
        val p = try { suCommand(cmd).start() } catch (e: Exception) { return "Root isn't available." }
        while (p.isAlive) {
            onProgress((sizeKb(tmp).toFloat() / total).coerceIn(0f, 0.99f))
            Thread.sleep(600)
        }
        val out = p.inputStream.bufferedReader().readText()
        onProgress(1f)
        return if (out.contains("done") && isGameDir(COPY_TARGET)) null else "The copy didn't finish."
    }
}
