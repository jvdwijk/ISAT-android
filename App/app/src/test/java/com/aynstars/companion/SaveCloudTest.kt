package com.aynstars.companion

import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import thor.steam.CloudIn
import thor.steam.CloudOut
import thor.steam.SteamCloudSaves

/** The whole save sync against a small fake Steam Cloud: who wins, when it asks, and what is backed up. */
class SaveCloudTest {
    @get:Rule val tmp = TemporaryFolder()

    private val prefix = "%GameInstall%www/save/"
    private val steam = sortedMapOf<String, Pair<ByteArray, Long>>() // name → content, time in seconds
    private val calls = mutableListOf<String>()
    private val prefs = FakePrefs()
    private lateinit var save: File
    private lateinit var server: ServerSocket
    private var uploading = ""
    private var downloadsWork = true

    @Before fun start() {
        SaveBackup.testRoot = File(tmp.newFolder(), "save-backups")
        save = tmp.newFolder("save")
        server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        Thread { while (true) { val c = runCatching { server.accept() }.getOrNull() ?: break; c.use { serve(it) } } }.apply { isDaemon = true }.start()
    }

    /** One plain HTTP request: GET gives a file, PUT stores one. */
    private fun serve(c: Socket) {
        val input = c.getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val b = input.read(); if (b < 0) return; head.append(b.toChar()) }
        val (verb, path) = head.lines().first().split(" ")
        val name = path.removePrefix("/")
        var status = "200 OK"
        var data = ByteArray(0)
        if (verb == "PUT") {
            val size = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
            steam[name] = ByteArray(size) { input.read().toByte() } to 5000L
        } else if (downloadsWork) data = steam.getValue(name).first else status = "500 No"
        c.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(data); flush() }
    }

    @After fun stop() {
        server.close()
        SaveBackup.testRoot = null
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b)

    private fun call(method: String, body: ByteArray): CloudIn {
        calls += method
        val q = CloudIn(body)
        val host = "127.0.0.1:${server.localPort}"
        val pb = CloudOut()
        when (method) {
            "GetAppFileChangelist" -> for ((n, f) in steam) pb.bytes(
                2, CloudOut().text(1, prefix + n).bytes(2, sha(f.first)).long(3, f.second).int(4, f.first.size).build(),
            )
            "ClientFileDownload" -> pb.text(7, host).text(8, "/" + q.text(2).removePrefix(prefix))
            "BeginAppUploadBatch" -> pb.long(1, 1L)
            "ClientBeginFileUpload" -> {
                uploading = q.text(6).removePrefix(prefix)
                pb.bytes(2, CloudOut().text(1, host).text(2, "/$uploading").build())
            }
            "ClientCommitFileUpload" -> pb.flag(1, true)
        }
        return CloudIn(pb.build())
    }

    private fun sync(full: Boolean = true, pick: SaveCloud.Pick? = null) = SaveCloud.sync(::call, save, prefs, full, pick)
    private fun here(name: String, text: String, seconds: Long) = File(save, name).apply { writeText(text); setLastModified(seconds * 1000) }
    private fun onSteam(name: String, text: String, seconds: Long) { steam[name] = text.toByteArray() to seconds }
    private fun hereText(name: String) = File(save, name).readText()
    private fun steamText(name: String) = String(steam.getValue(name).first)
    private fun transfers() = calls.filter { it != "GetAppFileChangelist" }

    /** Synced once, then both sides played on. */
    private fun clash(): SaveCloud.Clash {
        here("file1.rpgsave", "start", 1000); here("global.rpgsave", "g", 1000)
        sync()
        here("file1.rpgsave", "thor", 2000); here("global.rpgsave", "g-thor", 2000)
        onSteam("file1.rpgsave", "pc", 3000); onSteam("global.rpgsave", "g-pc", 3000)
        onSteam("file2.rpgsave", "pc only", 3000)
        calls.clear()
        return sync().clash!!
    }

    @Test fun oneSideChangedNeedsNoQuestion() {
        here("file1.rpgsave", "start", 1000)
        assertNull(sync().clash)
        assertEquals("start", steamText("file1.rpgsave"))
        here("file1.rpgsave", "thor", 2000)
        assertNull(sync().clash)
        assertEquals("thor", steamText("file1.rpgsave"))
        onSteam("file1.rpgsave", "pc", 9000)
        assertNull(sync().clash)
        assertEquals("pc", hereText("file1.rpgsave"))
    }

    @Test fun bothChangedAsksAndMovesNothing() {
        val c = clash()
        assertEquals(emptyList<String>(), transfers())
        assertEquals("thor", hereText("file1.rpgsave"))
        assertEquals("pc", steamText("file1.rpgsave"))
        assertEquals(listOf(2_000_000L, 3_000_000L), listOf(c.deviceTime, c.steamTime))
        assertEquals(listOf(1, 2), listOf(c.deviceSlots, c.steamSlots))
        assertNotNull(sync(full = false).clash) // leaving the game asks too, and sends nothing
        assertEquals(emptyList<String>(), transfers())
    }

    @Test fun differentSavesNeverSyncedAsk() {
        here("file1.rpgsave", "thor", 2000)
        onSteam("file1.rpgsave", "pc", 1000)
        assertNotNull(sync().clash)
        assertEquals("pc", steamText("file1.rpgsave"))
    }

    @Test fun keepingThisDeviceBacksSteamUpFirst() {
        val c = clash()
        assertNull(sync(pick = SaveCloud.Pick(SteamCloudSaves.Side.DEVICE, c)).clash)
        assertEquals("thor", steamText("file1.rpgsave"))
        assertEquals("g-thor", steamText("global.rpgsave"))
        val b = SaveBackup.all().single { it.kind == SaveBackup.Kind.FROM_STEAM }
        assertEquals("pc", File(b.dir, "file1.rpgsave").readText())
        assertEquals("g-pc", File(b.dir, "global.rpgsave").readText())
        assertEquals("pc only", File(b.dir, "file2.rpgsave").readText())
        calls.clear()
        assertNull(sync().clash) // settled
        assertEquals(emptyList<String>(), transfers())
    }

    @Test fun keepingSteamsBacksThisDeviceUpFirst() {
        val c = clash()
        assertNull(sync(pick = SaveCloud.Pick(SteamCloudSaves.Side.STEAM, c)).clash)
        assertEquals("pc", hereText("file1.rpgsave"))
        assertEquals("g-pc", hereText("global.rpgsave"))
        assertEquals("pc", steamText("file1.rpgsave"))
        val b = SaveBackup.all().single { it.kind == SaveBackup.Kind.BEFORE_CLOUD }
        assertEquals("thor", File(b.dir, "file1.rpgsave").readText())
        assertNull(sync().clash)
    }

    @Test fun noBackupNoUpload() {
        val c = clash()
        downloadsWork = false
        assertTrue(runCatching { sync(pick = SaveCloud.Pick(SteamCloudSaves.Side.DEVICE, c)) }.isFailure)
        assertEquals("pc", steamText("file1.rpgsave"))
        assertEquals(0, SaveBackup.all().size)
    }

    @Test fun anUploadBacksUpWhatItReplacesOnSteam() {
        here("file1.rpgsave", "start", 1000); here("file2.rpgsave", "two", 1000)
        sync()
        assertEquals(0, SaveBackup.all().size) // nothing was replaced
        here("file1.rpgsave", "thor", 2000)
        sync(full = false)
        assertEquals("thor", steamText("file1.rpgsave"))
        val b = SaveBackup.all().single()
        assertEquals(SaveBackup.Kind.BEFORE_UPLOAD, b.kind)
        assertEquals("start", File(b.dir, "file1.rpgsave").readText())
        assertEquals("two", File(b.dir, "file2.rpgsave").readText()) // a restore removes slots the backup lacks
    }

    @Test fun onlyTheNewestUploadBackupsStay() {
        here("file1.rpgsave", "0", 1000)
        sync()
        for (i in 1..SaveBackup.KEEP_AUTO + 2) { here("file1.rpgsave", "$i", 1000L + i); sync() }
        val kept = SaveBackup.all()
        assertEquals(SaveBackup.KEEP_AUTO, kept.size)
        assertEquals("${SaveBackup.KEEP_AUTO + 1}", File(kept.first().dir, "file1.rpgsave").readText())
    }

    @Test fun ourOwnFileStaysHere() {
        here("nwcompat.json", "{}", 1000)
        sync()
        assertEquals(emptySet<String>(), steam.keys)
        assertTrue(!SaveCloud.localChanged(save, prefs))
    }

    @Test fun aPickForOlderSavesAsksAgain() {
        val c = clash()
        onSteam("file1.rpgsave", "pc later", 4000)
        assertNotNull(sync(pick = SaveCloud.Pick(SteamCloudSaves.Side.DEVICE, c)).clash)
        assertEquals("pc later", steamText("file1.rpgsave"))
        assertEquals("thor", hereText("file1.rpgsave"))
    }

    @Test fun settingsNeverAsk() {
        here("config.rpgsave", "thor", 2000)
        onSteam("config.rpgsave", "pc", 3000)
        assertNull(sync().clash)
        assertEquals("pc", hereText("config.rpgsave"))
    }

    /** SharedPreferences in memory: only what SaveCloud uses. */
    private class FakePrefs : SharedPreferences, SharedPreferences.Editor {
        val map = HashMap<String, Any?>()
        override fun getAll() = map
        override fun getString(k: String?, d: String?) = map[k] as String? ?: d
        override fun getLong(k: String?, d: Long) = map[k] as Long? ?: d
        override fun getInt(k: String?, d: Int) = d
        override fun getFloat(k: String?, d: Float) = d
        override fun getBoolean(k: String?, d: Boolean) = d
        override fun getStringSet(k: String?, d: MutableSet<String>?) = d
        override fun contains(k: String?) = k in map
        override fun edit() = this
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun putString(k: String, v: String?) = apply { map[k] = v }
        override fun putLong(k: String, v: Long) = apply { map[k] = v }
        override fun putInt(k: String, v: Int) = this
        override fun putFloat(k: String, v: Float) = this
        override fun putBoolean(k: String, v: Boolean) = this
        override fun putStringSet(k: String, v: MutableSet<String>?) = this
        override fun remove(k: String) = apply { map.remove(k) }
        override fun clear() = apply { map.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }
}
