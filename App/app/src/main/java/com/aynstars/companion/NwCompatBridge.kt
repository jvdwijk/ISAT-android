package com.aynstars.companion

import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The native half of nwcompat (vendor/nwcompat, MIT): exposed to JS as `window.nwcompat`.
 * Ported from fifomori/android's NwCompat.java (MIT, © cafeed28) — same method names and
 * return formats, because nwcompat's node/fs.js calls them directly.
 *
 * Differences from the original: every path (not only read/write) resolves against the game
 * folder, matching Node, where relative paths resolve against process.cwd() (= game folder in
 * nwcompat); rename overwrites like Node's fs.rename; the unused async API is left out.
 */
class NwCompatBridge(
    private val gameDir: String,
    private val dataDir: String,
    private val key: String,
    private val hostVersion: String,
    private val mods: ModLayer,
) {
    private fun resolve(path: String): File {
        val f = File(path)
        return if (f.isAbsolute) f else File(gameDir, path)
    }

    /** For reads only: an ON mod's copy first (Mods.kt). Writes always go to the game folder. */
    private fun resolveRead(path: String): File = mods.find(path) ?: resolve(path)

    @JavascriptInterface
    fun getNativeInfo(): String {
        val webView = WebView.getCurrentWebViewPackage()
        return JSONObject()
            .put("dataDirectory", dataDir)
            .put("gameDirectory", gameDir)
            .put("key", key)
            .put("webViewPackage", webView?.packageName ?: "unknown")
            .put("webViewVersion", webView?.versionName ?: "unknown")
            .put("hostVersion", hostVersion)
            .toString()
    }

    /** -1: missing, 1: file, 2: directory. */
    @JavascriptInterface
    fun fsStat(path: String): Int {
        val f = resolveRead(path)
        return when {
            f.isFile -> 1
            f.isDirectory -> 2
            else -> -1
        }
    }

    /** Names joined with ':' (nwcompat splits on it). */
    @JavascriptInterface
    fun fsReadDir(path: String): String =
        ((resolve(path).list()?.toList() ?: emptyList()) + mods.extraNames(path)).distinct().joinToString(":")

    @JavascriptInterface
    fun fsMkDir(path: String) {
        resolve(path).mkdir()
    }

    /** Base64 of the file, or null when it doesn't exist (nwcompat throws ENOENT on null). */
    @JavascriptInterface
    fun fsReadFile(path: String): String? {
        val f = resolveRead(path)
        if (!f.isFile) return null
        return try {
            Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "fsReadFile $path", e)
            null
        }
    }

    @JavascriptInterface
    fun fsWriteFile(path: String, data: ByteArray) {
        try {
            resolve(path).writeBytes(data)
        } catch (e: Exception) {
            Log.e(TAG, "fsWriteFile $path", e)
        }
    }

    @JavascriptInterface
    fun fsUnlink(path: String) {
        try {
            Files.deleteIfExists(resolve(path).toPath())
        } catch (e: Exception) {
            Log.e(TAG, "fsUnlink $path", e)
        }
    }

    @JavascriptInterface
    fun fsRename(path: String, newPath: String) {
        try {
            Files.move(resolve(path).toPath(), resolve(newPath).toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            Log.e(TAG, "fsRename $path -> $newPath", e)
        }
    }

    companion object {
        private const val TAG = "ASAT-fs"
    }
}
