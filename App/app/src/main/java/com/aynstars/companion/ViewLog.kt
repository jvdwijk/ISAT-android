package com.aynstars.companion

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small diary of the game view's size, to catch the "zoomed in, couldn't zoom out" bug the
 * player saw once (2026-12-18, side bars probably zoomed too, not reproducible). asat-parts writes
 * a line whenever the page's size, page scale or the game's picture scale changes; the activity
 * writes one when the WebView is laid out at a new size or the configuration changes.
 * Kept in the app's own storage so it survives a restart; last [MAX] lines only.
 * Read: adb shell run-as com.aynstars.companion cat files/view-log.txt
 */
object ViewLog {
    private const val MAX = 400
    @Volatile private var file: File? = null
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(filesDir: File) { file = File(filesDir, "view-log.txt") }

    @Synchronized
    fun add(source: String, line: String) {
        val f = file ?: return
        runCatching {
            val lines = if (f.isFile) f.readLines() else emptyList()
            val keep = if (lines.size >= MAX) lines.takeLast(MAX - 1) else lines
            f.writeText((keep + "${time.format(Date())} $source ${line.take(400)}").joinToString("\n", postfix = "\n"))
        }
    }
}
