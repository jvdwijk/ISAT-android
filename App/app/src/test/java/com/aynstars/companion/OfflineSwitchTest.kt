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

    /** Every place that makes a SteamClient is one of the four known ones; a new one needs the guard too. */
    @Test fun everySteamClientIsGuarded() {
        val dir = listOf("src/main/java", "app/src/main/java").map(::File).first { it.isDirectory }
        val found = dir.walkTopDown().filter { it.extension == "kt" }.associate { f ->
            val t = f.readText()
            f.name to (Regex("""\bSteamClient\(""").findAll(t).count() to Regex("""\bblocked\((?!what)""").findAll(t).count())
        }.filterValues { it.first > 0 }
        assertEquals(mapOf("GameDownload.kt" to (2 to 2), "SteamAccount.kt" to (1 to 1), "SteamPresence.kt" to (1 to 1)), found.toSortedMap().toMap())
        assertTrue(BuildConfig.DEBUG)
    }
}
