package com.aynstars.companion

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The debug-only offline test switch (`--ez steamOffline true`): no Steam session of any kind while it is on. */
class OfflineSwitchTest {
    @After fun off() { SteamAccount.debugOffline = false }

    @Test fun offByDefault() {
        assertFalse(SteamAccount.debugOffline)
        assertFalse(SteamAccount.blocked("sync"))
    }

    /** Called for real, for both games: with the switch on, none of these may start a Steam thread. */
    @Test fun nothingStartsWhileOn() {
        SteamAccount.debugOffline = true
        for (game in Game.entries) {
            val dl = GameDownload.of(game)
            assertEquals("Offline test: no Steam.", dl.start(File("no-such-folder")))
            dl.checkLatest(0L)
            SteamPresence.start(game) {}
        }
        SteamAccount.signIn(emptyList())
        assertFalse(SteamAccount.state.value.running)
        val steam = Thread.getAllStackTraces().keys.map { it.name }.filter { it.startsWith("steam-") || it == "asat-download" }
        assertEquals(emptyList<String>(), steam)
    }

    /** Every place in the app that gets itself a Steam session is a known one with a guard; a new one needs the guard too. */
    @Test fun everySteamSessionIsGuarded() {
        val dir = listOf("src/main/java", "app/src/main/java").map(::File).first { it.isDirectory }.resolve("com")
        val code = dir.walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }
        fun count(r: String) = code.mapValues { Regex(r).findAll(it.value).count() }.filterValues { it > 0 }
        // The shared code makes the connections; the app makes sessions in one place, and hands them out by login id.
        assertEquals(emptyMap<String, Int>(), count("""\bSteamClient\("""))
        assertEquals(mapOf("SteamAccount.kt" to 1), count("""\bSteamSession\("""))
        val uses = mapOf("GameDownload.kt" to 2, "SteamAccount.kt" to 1, "SteamPresence.kt" to 1)
        assertEquals(uses, count("""\bsession\(LOGIN_ID\)|\bSteamSession\.anonymous\("""))
        assertEquals(uses, count("""\bblocked\((?!what)""").filterKeys { it in uses })
        assertTrue(BuildConfig.DEBUG)
    }
}
