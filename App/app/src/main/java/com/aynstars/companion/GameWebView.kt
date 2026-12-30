package com.aynstars.companion

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import java.io.FileInputStream

/**
 * WebView running the player's own In Stars and Time `www/` folder, with nwcompat's shims.
 * Settings and the serving scheme follow fifomori/android's OmoWebView (MIT), as ported in
 * Omori Dual Space.
 *
 * Requests to http://game/<path> are answered from APK assets first (our index.html,
 * nwcompat, asat-parts, asat-mods.js), then from an ON mod (Mods.kt), otherwise from the game folder.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class GameWebView(
    context: Context,
    gameDir: String,
    nwcompat: NwCompatBridge,
    asat: AsatBridge,
    mods: ModLayer,
    /** The game page's process is gone (crash or out of memory); this view is dead. */
    onGone: (crashed: Boolean) -> Unit,
) : WebView(context) {

    init {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        addJavascriptInterface(nwcompat, "nwcompat")
        addJavascriptInterface(asat, "asatNative")
        addJavascriptInterface(mods, "asatMods")

        webViewClient = GameClient(context.assets, gameDir, mods, onGone)
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val line = "${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})"
                when (m.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> Log.e(JS_TAG, line)
                    ConsoleMessage.MessageLevel.WARNING -> Log.w(JS_TAG, line)
                    else -> Log.i(JS_TAG, line)
                }
                return true
            }
        }

        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        keepScreenOn = true
        overScrollMode = OVER_SCROLL_NEVER
        // Controller input is handled natively (ThorPad); the page must never take key focus
        // into an HTML element.
        isFocusable = false
        isFocusableInTouchMode = false

        settings.apply {
            javaScriptEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            // A pinch or two-finger touch zoomed the whole page in Omori Dual Space (0.6.52); the
            // WebView allows zoom unless told otherwise. A possible 2nd cause of our zoomed picture.
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
    }

    fun start() = loadUrl("http://game/index.html")

    private class GameClient(
        private val assets: AssetManager,
        gameDir: String,
        private val mods: ModLayer,
        private val onGone: (Boolean) -> Unit,
    ) : WebViewClient() {
        private val game = File(gameDir)
        private val assetFiles: Set<String> = listAssets(assets, "")

        // Without this Android closes the whole app when the page's process dies.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.e(TAG, "game page gone, crashed=${detail.didCrash()}")
            onGone(detail.didCrash())
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.url.host != "game") return null
            // Raw path + lenient decoding (from Omori Dual Space: RPG Maker games request file
            // names with a raw "%" unencoded; Uri.getPath() mangles such an invalid escape).
            val path = decodeLenient(request.url.encodedPath ?: return null).trimStart('/')
            if (path.isEmpty() || path.contains('\u0000') || path.contains("..")) {
                Log.w(TAG, "rejected path: ${request.url}")
                return null
            }

            // Achievement icons (asat-parts 4a): Steam's images, cached in app storage, same origin.
            if (path.startsWith("asat-ach/")) {
                val f = AchievementList.icon(path.removePrefix("asat-ach/")) ?: return null
                return WebResourceResponse("image/jpeg", null, FileInputStream(f))
            }
            val stream = when {
                path in assetFiles -> assets.open(path)
                mods.find(path) != null -> FileInputStream(mods.find(path)!!)
                else -> {
                    val f = File(game, path)
                    if (!f.isFile) {
                        Log.i(TAG, "not found: $path")
                        return null
                    }
                    FileInputStream(f)
                }
            }
            return WebResourceResponse(mimeType(path), null, stream).apply {
                responseHeaders = mapOf("Cache-Control" to "no-cache", "Pragma" to "no-cache")
            }
        }

        private fun mimeType(path: String): String {
            val ext = path.substringAfterLast('.', "").lowercase()
            return EXTRA_MIME[ext]
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }

        companion object {
            /** Decodes valid %XX escapes (as UTF-8); a '%' not followed by two hex digits stays literal. */
            fun decodeLenient(s: String): String {
                if ('%' !in s) return s
                val out = java.io.ByteArrayOutputStream(s.length)
                var i = 0
                while (i < s.length) {
                    val c = s[i]
                    val h1 = if (c == '%' && i + 2 < s.length) Character.digit(s[i + 1], 16) else -1
                    val h2 = if (h1 >= 0) Character.digit(s[i + 2], 16) else -1
                    if (h1 >= 0 && h2 >= 0) {
                        out.write(h1 * 16 + h2)
                        i += 3
                    } else {
                        out.write(c.toString().toByteArray(Charsets.UTF_8))
                        i++
                    }
                }
                return out.toString(Charsets.UTF_8.name())
            }

            private val EXTRA_MIME = mapOf(
                "js" to "text/javascript",
                "json" to "application/json",
                "html" to "text/html",
                "css" to "text/css",
                "ogg" to "audio/ogg",
                "webm" to "video/webm",
            )

            /** Every file under assets/, as "dir/file" paths. Only our handful of files. */
            private fun listAssets(assets: AssetManager, dir: String): Set<String> {
                val out = mutableSetOf<String>()
                val names = assets.list(dir) ?: return out
                for (name in names) {
                    val path = if (dir.isEmpty()) name else "$dir/$name"
                    val children = assets.list(path)
                    if (children.isNullOrEmpty()) out.add(path) else out.addAll(listAssets(assets, path))
                }
                return out
            }
        }
    }

    companion object {
        private const val TAG = "ASAT-web"
        private const val JS_TAG = "ASAT-js"
    }
}
