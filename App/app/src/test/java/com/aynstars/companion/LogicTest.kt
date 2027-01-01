package com.aynstars.companion

import `in`.dragonbra.javasteam.types.KeyValue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import thor.steam.CloudIn
import thor.steam.CloudOut
import thor.steam.DownloadException
import thor.steam.DownloadProblem
import thor.steam.StallWatch
import thor.steam.SteamDepot
import thor.steam.SteamDownload
import thor.steam.SteamLibrary

/** App logic that runs without a device: updates, the Steam depot choice, mod zips, Steam Cloud's protobuf, the game folder. */
class LogicTest {
    @get:Rule val tmp = TemporaryFolder()

    // ── Problem report ──────────────────────────────────────────────────────

    @Test fun reportHasNoSteamIdentity() {
        val out = ProblemReport.clean(
            "user Star.Gazer (stargazer99) id 76561190000000001 [U:1:42] STEAM_0:1:21\n" +
                "token=eyJhbGciOi.eyJzdWIi.x-Y_z mail stargazer99@example.com https://s.team/q/1/123456 STAR.GAZER",
            listOf("stargazer99", "Star.Gazer", null, " "),
        )
        assertEquals(
            "user [name] ([name]) id [Steam ID] [Steam ID] [Steam ID]\n" +
                "token=[token] mail [e-mail] https://[sign-in link] [name]",
            out,
        )
    }

    @Test fun reportKeepsTheRestOfTheLog() {
        val log = "12-30 12:00:00 E asat-js: TypeError at js/plugins/a.js:12, 1700000000000 ms, 7656119 B"
        assertEquals(log, ProblemReport.clean(log, listOf(null)))
        // A nickname of one letter only goes where it stands alone; signs in a name are taken literally.
        assertEquals("[name] at js/plugins/a_b.js", ProblemReport.clean("p at js/plugins/a_b.js", listOf("p", "(.*)")))
    }

    // ── Updater ─────────────────────────────────────────────────────────────

    @Test fun dialogueReadsTopToBottom() {
        val boxes = group(listOf(
            Line(1, "a", "ONE", "", "first"),
            Line(2, "a", "ONE", "", "second"),
            Line(3, "a", "TWO", "", "third"),
            Line(4, "b", "TWO", "", "another conversation"),
        ))
        assertEquals(listOf(listOf(1, 2), listOf(3), listOf(4)), boxes.map { b -> b.lines.map { it.id } })
    }

    /** The prologue has no names, only portraits that all start with "mc_" (player, 2027-01-01). */
    @Test fun dialogueWithoutNamesSplitsByPortrait() {
        val boxes = group(listOf(
            Line(1, "a", "", "mc_ana_happy_1[BUST]", "one"),
            Line(2, "a", "", "mc_ana_sad_2[BUST]", "same person, another mood"),
            Line(3, "a", "", "mc_bo_happy_1[BUST]", "someone else"),
            Line(4, "a", "", "", "narration"),
            Line(5, "a", "", "A_happy_1[BUST]", "one letter"),
            Line(6, "a", "", "A_sad_1[BUST]", "still them"),
            Line(7, "a", "", "B_sad_1[BUST]", "not them"),
        ))
        assertEquals(listOf(listOf(1, 2), listOf(3), listOf(4), listOf(5, 6), listOf(7)), boxes.map { b -> b.lines.map { it.id } })
    }

    /** Battle sheets hold 8 cells per person, other sheets one person per cell (player, 2027-01-01). */
    @Test fun dialogueSplitsFaceSheets() {
        val boxes = group(listOf(
            Line(1, "a", "", "xxx_small#0", "one"),
            Line(2, "a", "", "xxx_small#1", "two"),
            Line(3, "a", "", "xxx_small#1", "two again"),
            Line(4, "a", "", "xxx_small#12", "three"),
            Line(5, "a", "", "xxx_battle_1#0", "four"),
            Line(6, "a", "", "xxx_battle_1#7", "four, another mood"),
            Line(7, "a", "", "xxx_battle_1#8", "five"),
        ))
        assertEquals(listOf(listOf(1), listOf(2, 3), listOf(4), listOf(5, 6), listOf(7)), boxes.map { b -> b.lines.map { it.id } })
    }

    @Test fun versionCompare() {
        assertTrue(Updater.newer("0.1.30", "0.1.29"))
        assertTrue(Updater.newer("0.2.0", "0.1.99"))
        assertTrue(Updater.newer("0.2.1", "0.2"))
        assertFalse(Updater.newer("0.2.0", "0.2.0"))
        assertFalse(Updater.newer("0.2", "0.2.0"))
        assertFalse(Updater.newer("0.1.9", "0.1.10"))
        assertFalse(Updater.newer("v0.3.0", "0.2.0")) // unparsable: never newer
        assertFalse(Updater.newer("0.3.0-beta", "0.2.0"))
    }

    // ── Steam depot ─────────────────────────────────────────────────────────

    private fun depot(id: String, os: String?, lang: String?, gid: String?, size: String = "100", nested: Boolean = true): KeyValue {
        val d = KeyValue(id)
        val config = KeyValue("config")
        if (os != null) config.children.add(KeyValue("oslist", os))
        if (lang != null) config.children.add(KeyValue("language", lang))
        d.children.add(config)
        val manifests = KeyValue("manifests")
        if (gid != null) {
            // Newer app info nests the gid; older has it as the value of "public".
            val pub = if (nested) KeyValue("public").also {
                it.children.add(KeyValue("gid", gid)); it.children.add(KeyValue("size", size)); it.children.add(KeyValue("download", "50"))
            } else KeyValue("public", gid)
            manifests.children.add(pub)
        }
        d.children.add(manifests)
        return d
    }

    private fun appInfo(vararg depots: KeyValue, wrapped: Boolean = false): KeyValue {
        val list = KeyValue("depots").also { d -> depots.forEach { d.children.add(it) } }
        list.children.add(KeyValue("branches")) // not a depot: no number
        val root = KeyValue("root")
        if (wrapped) root.children.add(KeyValue("appinfo").also { it.children.add(list) }) else root.children.add(list)
        return root
    }

    @Test fun depotsWithAPublicManifest() {
        val list = SteamLibrary.depots(SteamLibrary.root(appInfo(
            depot("1677311", null, null, "5338545446407094124", size = "560188208"),
            depot("1677312", "windows", null, null), // no public manifest
            depot("1677313", "macos", null, "7", nested = false),
        )))
        assertEquals(listOf(1677311, 1677313), list.map { it.id })
        assertEquals(SteamDepot(1677311, "", "", 5338545446407094124L, 560188208L, 50L), list[0])
        assertEquals(0L, list[1].size)
    }

    @Test fun depotsUnderAppinfo() {
        assertEquals(listOf(1), SteamLibrary.depots(SteamLibrary.root(appInfo(depot("1", null, null, "9"), wrapped = true))).map { it.id })
        assertEquals(emptyList<SteamDepot>(), SteamLibrary.depots(KeyValue("root")))
    }

    @Test fun pickTheWindowsDepot() {
        fun d(id: Int, os: String, lang: String) = SteamDepot(id, os, lang, id.toLong(), 1, 1)
        // ISAT today: one depot, no os list, no language.
        assertEquals(1, SteamLibrary.windowsDepot(listOf(d(1, "", "")))?.id)
        // A Windows depot beats one without an os list; no language beats English.
        assertEquals(3, SteamLibrary.windowsDepot(listOf(d(1, "", ""), d(2, "windows", "english"), d(3, "windows", "")))?.id)
        assertEquals(2, SteamLibrary.windowsDepot(listOf(d(1, "", ""), d(2, "windows", "english")))?.id)
        // Other systems and other languages never.
        assertNull(SteamLibrary.windowsDepot(listOf(d(1, "macos", ""), d(2, "linux", ""), d(3, "windows", "german"))))
        assertEquals(4, SteamLibrary.windowsDepot(listOf(d(1, "macos", ""), d(4, "windows,macos", "")))?.id)
    }

    // ── Mod zips ────────────────────────────────────────────────────────────

    @Test fun onlySafePathsFromAZip() {
        assertTrue(ModInstall.safe("www/js/plugins/Mod.js"))
        assertFalse(ModInstall.safe("/etc/passwd"))
        assertFalse(ModInstall.safe("www/../../save/file1.rpgsave"))
        assertFalse(ModInstall.safe("./www/x.js"))
        assertFalse(ModInstall.safe("www\\js\\x.js"))
    }

    @Test fun theShallowestWwwFolder() {
        assertEquals("16x9 Widescreen/www/", ModInstall.wwwPrefix(listOf(
            "16x9 Widescreen/readme.txt", "16x9 Widescreen/www/js/plugins/A.js", "16x9 Widescreen/www/old/www/B.js",
        )))
        assertEquals("Mod/www/", ModInstall.wwwPrefix(listOf("Pack/Mod/www/a.js", "Mod/www/b.js")))
        assertEquals("WWW/", ModInstall.wwwPrefix(listOf("WWW/js/a.js")))
        assertNull(ModInstall.wwwPrefix(listOf("js/a.js", "readme.txt", "www"))) // "www" with nothing inside
    }

    @Test fun modNames() {
        assertEquals("16x9-Widescreen", ModInstall.nameFrom("16x9 Widescreen/www/", "zip"))
        assertEquals("Some-Mod.zip", ModInstall.nameFrom("www/", "Some Mod.zip"))
        assertEquals("mod", ModInstall.nameFrom("www/", "..."))
        assertEquals(40, ModInstall.nameFrom("${"x".repeat(60)}/www/", "z").length)
    }

    // ── Steam Cloud protobuf ────────────────────────────────────────────────

    @Test fun protobufRoundTrip() {
        val inner = CloudOut().text(1, "file1.rpgsave").long(2, 123L).build()
        val data = CloudOut()
            .int(1, 1677310)
            .long(2, Long.MAX_VALUE)
            .flag(3, true)
            .text(4, "Ünïcode ✦")
            .bytes(5, byteArrayOf(0, 1, 2, -1))
            .bytes(6, inner).bytes(6, inner)
            .text(7, "a").text(7, "b")
            .build()
        val m = CloudIn(data)
        assertEquals(1677310L, m.long(1))
        assertEquals(Long.MAX_VALUE, m.long(2))
        assertTrue(m.flag(3))
        assertEquals("Ünïcode ✦", m.text(4))
        assertArrayEquals(byteArrayOf(0, 1, 2, -1), m.bytes(5))
        assertEquals(listOf("file1.rpgsave", "file1.rpgsave"), m.parts(6).map { it.text(1) })
        assertEquals(123L, m.parts(6)[0].long(2))
        assertEquals(listOf("a", "b"), m.texts(7))
        assertEquals("b", m.text(7)) // a single read takes the last, like protobuf
        assertFalse(m.has(8))
        assertEquals(0L, m.long(8))
        assertEquals("", m.text(8))
    }

    @Test fun protobufFixedFieldsAreRead() {
        // Field 1 fixed64 = 7, field 2 fixed32 = 0xFFFFFFFF (unsigned).
        val data = byteArrayOf(0x09, 7, 0, 0, 0, 0, 0, 0, 0, 0x15, -1, -1, -1, -1)
        val m = CloudIn(data)
        assertEquals(7L, m.long(1))
        assertEquals(0xFFFFFFFFL, m.long(2))
    }

    // ── The game folder ─────────────────────────────────────────────────────

    private fun gameDir(title: String = "IN STARS AND TIME v1.0", system: Boolean = true): File {
        val www = tmp.newFolder()
        File(www, "index.html").writeText("<html><title>$title</title></html>")
        if (system) File(www, "data").apply { mkdirs() }.resolve("System.json").writeText("{}")
        return www
    }

    @Test fun theGameFolderIsRecognised() {
        assertTrue(GameSetup.isGameDir(gameDir().path))
        assertTrue(GameSetup.isGameDir(gameDir("in stars and time").path))
        assertFalse(GameSetup.isGameDir(gameDir("OMORI").path)) // another RPG Maker game
        assertFalse(GameSetup.isGameDir(gameDir(system = false).path))
        assertFalse(GameSetup.isGameDir(tmp.newFolder().path))
        assertFalse(GameSetup.isGameDir(null))
    }

    // ── Two games ───────────────────────────────────────────────────────────

    private fun www(title: String): File = tmp.newFolder().also {
        File(it, "index.html").writeText("<title>$title</title>")
        File(it, "data").mkdirs()
        File(it, "data/System.json").writeText("{}")
    }

    @Test fun eachGameIsToldApart() {
        val isat = www("In Stars and Time").path
        val prologue = www("START AGAIN START AGAIN START AGAIN: a prologue").path
        assertEquals(Game.ISAT, Game.at(isat))
        assertEquals(Game.PROLOGUE, Game.at(prologue))
        assertNull(Game.at(www("Another game").path))
        assertFalse(GameSetup.isGameDir(prologue, Game.ISAT))
        assertFalse(GameSetup.isGameDir(isat, Game.PROLOGUE))
    }

    @Test fun launcherTabsHoldEveryGameOnceWithThePrologueOnTheLeft() {
        assertEquals(listOf(Game.PROLOGUE, Game.ISAT), Game.tabs)
        assertEquals(Game.values().toSet(), Game.tabs.toSet())
    }

    @Test fun theGamesShareNoFolder() {
        val (a, b) = Game.values().toList()
        assertTrue(a.dir != b.dir && a.backups != b.backups && a.dirKey != b.dirKey && a.appId != b.appId)
        assertEquals("gameDir", Game.ISAT.dirKey) // installs from before there were two
        assertEquals(Game.ISAT, Game.byId(null))
        assertEquals(Game.ISAT, Game.byId("unknown"))
        assertEquals(Game.PROLOGUE, Game.byId("prologue"))
    }

    @Test fun onlyInStarsAndTimeSyncsWithSteamCloud() {
        assertNull(SteamAccount.cloudDir(www("START AGAIN START AGAIN START AGAIN: a prologue").path))
        assertNull(SteamAccount.cloudDir(null))
        val isat = www("In Stars and Time").path
        assertEquals(File(isat, "save"), SteamAccount.cloudDir(isat))
    }

    /** The download folder: www/ inside, as GameDownload.scan() gets it. */
    private fun downloadDir(): File = tmp.newFolder().also { gameDir().copyRecursively(File(it, "www")) }

    @Test fun aHalfDownloadedGameIsNotReady() {
        val dir = downloadDir()
        File(dir, GameDownload.UNFINISHED_FILE).writeText("")
        GameDownload.of(Game.ISAT).scan(dir)
        val s = GameDownload.of(Game.ISAT).state.value
        assertTrue(s.unfinished)
        assertEquals(GameDownload.Phase.Paused, s.phase)
        assertEquals(0L, s.installedGid)
    }

    @Test fun aCheckedGameIsReadyEvenWithALeftoverMarker() {
        val dir = downloadDir()
        File(dir, "asat-install.json").writeText("""{"gid":"42"}""")
        File(dir, GameDownload.UNFINISHED_FILE).writeText("") // killed between the record and the marker's delete
        GameDownload.of(Game.ISAT).scan(dir)
        val s = GameDownload.of(Game.ISAT).state.value
        assertFalse(s.unfinished)
        assertEquals(GameDownload.Phase.Installed, s.phase)
        assertEquals(42L, s.installedGid)
    }

    @Test fun aDownloadWithNoSignOfLifeCountsAsStalled() {
        var now = 1000L
        val watch = StallWatch(500L) { now }
        now += 499; assertFalse(watch.stalled)
        watch.alive()
        now += 499; assertFalse(watch.stalled)
        now += 1; assertTrue(watch.stalled)
    }

    @Test fun theFileCheckUsesTheInstalledManifest() {
        val cfg = tmp.newFolder()
        fun manifest(name: String, at: Long) = File(cfg, name).apply { writeText("x"); setLastModified(at) }
        val old = manifest("7_100.manifest", 1_000_000L)
        val new = manifest("7_200.manifest", 2_000_000L)
        manifest("70_300.manifest", 3_000_000L) // another depot
        manifest("7_200.manifest.sha", 4_000_000L)
        assertEquals(old, SteamDownload.manifestFile(cfg, 7, 100L)) // Steam went back a version
        assertEquals(new, SteamDownload.manifestFile(cfg, 7, 200L))
        assertEquals(new, SteamDownload.manifestFile(cfg, 7, null))
        assertEquals(new, SteamDownload.manifestFile(cfg, 7, Long.MAX_VALUE)) // the downloader's "none"
        assertNull(SteamDownload.manifestFile(cfg, 8, 100L))
        assertNull(SteamDownload.manifestFile(File(cfg, "missing"), 7, 100L))
    }

    @Test fun aLostConnectionIsNamed() {
        val lost = java.util.concurrent.CancellationException()
        assertTrue(GameDownload.failText(lost, "X").startsWith("Lost the connection"))
        assertTrue(GameDownload.failText(DownloadException(DownloadProblem.FAILED, cause = RuntimeException("x", lost)), "X").startsWith("Lost the connection"))
        assertEquals("Download failed: disk", GameDownload.failText(java.io.IOException("disk"), "X"))
    }

    @Test fun theNicknameShowsWhenSteamSentOne() {
        assertEquals("Star", SteamAccount.State(account = "login", nickname = "Star").shownName)
        assertEquals("login", SteamAccount.State(account = "login").shownName)
        assertEquals("login", SteamAccount.State(account = "login", nickname = " ").shownName)
        assertNull(SteamAccount.State().shownName)
    }

    // ── Save backups ────────────────────────────────────────────────────────

    private fun backupGame(): Pair<File, File> {
        SaveBackup.testRoot = File(tmp.newFolder(), "save-backups")
        val game = tmp.newFolder()
        return game to File(game, "save").apply { mkdirs() }
    }

    @Test fun playBacksUpOnlyChangedSaves() {
        val (game, save) = backupGame()
        File(save, "config.rpgsave").writeText("c")
        SaveBackup.auto(game.path)
        assertEquals(0, SaveBackup.all().size) // no slots yet
        File(save, "file1.rpgsave").writeText("one")
        SaveBackup.auto(game.path)
        File(save, "nwcompat.json").writeText("changes by itself")
        SaveBackup.auto(game.path)
        assertEquals(listOf(SaveBackup.Kind.AUTO), SaveBackup.all().map { it.kind })
        File(save, "file1.rpgsave").writeText("two")
        SaveBackup.auto(game.path)
        assertEquals(2, SaveBackup.all().size)
        save.listFiles()!!.forEach { it.delete() } // lost saves never push backups out
        SaveBackup.auto(game.path)
        assertEquals(2, SaveBackup.all().size)
        assertNull(SaveBackup.autoError)
    }

    @Test fun onlyOldAutomaticBackupsAreRemoved() {
        val (game, save) = backupGame()
        fun old(name: String) = File(SaveBackup.testRoot, name).apply { mkdirs(); File(this, "file1.rpgsave").writeText(name) }
        val mine = old("2020-01-01_00-00-00")
        val cloud = old("before-cloud_2020-01-01_00-00-00")
        val other = old("auto_notes")
        for (i in 10..21) old("auto_2021-01-${i}_00-00-00")
        File(save, "file1.rpgsave").writeText("now")
        SaveBackup.auto(game.path)
        val autos = SaveBackup.all().filter { it.kind == SaveBackup.Kind.AUTO }
        assertEquals(SaveBackup.KEEP_AUTO, autos.size)
        assertEquals("now", File(autos.first().dir, "file1.rpgsave").readText())
        assertEquals("2021-01-13_00-00-00", autos.last().stamp)
        assertTrue(mine.exists() && cloud.exists() && other.exists())
    }

    @Test fun restorePutsTheChosenBackupBack() {
        val (game, save) = backupGame()
        val slot = File(save, "file1.rpgsave").apply { writeText("first") }
        assertNull(SaveBackup.backup(game.path))
        slot.writeText("second")
        assertNull(SaveBackup.backup(game.path)) // same second: still its own folder
        slot.writeText("third")
        File(save, "file2.rpgsave").writeText("extra")
        assertNull(SaveBackup.restore(game.path, SaveBackup.all().last()))
        assertEquals("first", slot.readText())
        assertEquals(listOf("file1.rpgsave"), save.list()!!.toList())
        val safety = SaveBackup.all().single { it.kind == SaveBackup.Kind.BEFORE_RESTORE }
        assertNull(SaveBackup.restore(game.path, safety)) // and back again
        assertEquals("third", slot.readText())
        assertTrue(File(save, "file2.rpgsave").exists())
    }

    @Test fun aHalfMadeBackupIsNotListed() {
        val (game, save) = backupGame()
        File(SaveBackup.testRoot, "auto_2021-01-01_00-00-00.part").apply { mkdirs(); File(this, "file1.rpgsave").writeText("half") }
        assertEquals(0, SaveBackup.all().size)
        SaveBackup.testRoot = tmp.newFile() // can't be written into
        File(save, "file1.rpgsave").writeText("one")
        SaveBackup.auto(game.path)
        assertTrue(SaveBackup.autoError != null)
    }

    @Test fun aGameCopiedByHandIsReady() {
        GameDownload.of(Game.ISAT).scan(downloadDir())
        assertFalse(GameDownload.of(Game.ISAT).state.value.unfinished)
        assertEquals(0L, GameDownload.of(Game.ISAT).state.value.installedGid)
    }
}
