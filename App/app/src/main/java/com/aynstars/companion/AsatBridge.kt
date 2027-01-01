package com.aynstars.companion

import android.webkit.JavascriptInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Raw game state pushed by asat-parts (section 2/3). The app decides what to show. */
data class GameState(
    val scene: String? = null,
    val inBattle: Boolean = false,
    val gold: Int = 0,
    val battle: Battle? = null,
    // Exploring (a map is loaded and no battle runs)
    val mapId: Int = 0,
    /** Player tile and RPG Maker direction (2 down, 4 left, 6 right, 8 up). */
    val player: Triple<Int, Int, Int>? = null,
    val party: List<Member> = emptyList(),
    /** The game's own stat names for [Member.params] (Max HP, Attack, Defense, Atk.Speed, Luck). */
    val paramNames: List<String> = emptyList(),
    /** Gear can change now (on the map, nothing running). */
    val canGear: Boolean = false,
    val preview: Preview? = null,
    /** A scene the game plays by itself (asat-parts 3c): the companion goes quiet. */
    val story: Boolean = false,
    /** Our options from the game's OPTIONS menu (asat-parts 1e). */
    val opts: Opts = Opts(),
    /** Map markers on seen tiles: x, y, kind (save | talk). */
    val marks: List<Marker> = emptyList(),
    /** Dim When Idle (asat-parts 1e): minutes without activity before the 2nd screen dims (0 = off). */
    val dimIdle: Int = 0,
    /** When the player last pressed anything in the game (ms, 10 s steps). */
    val activeAt: Long = 0,
    /** An achievement just unlocked (asat-parts 4a), sent for 8 s. */
    val achUnlock: AchUnlock? = null,
    /** Pushes received (debug). */
    val updates: Long = 0,
) {
    /** A game is running (not the title / boot). */
    val inGame get() = inBattle || player != null
}

/** Option values as indexes: scenes 0 MAP / 1 STAR / 2 DIALOGUE; the rest 0 OFF / 1 ON. */
data class Opts(
    val scenes: Int = 2,
    val markers: Boolean = true,
    /** Hidden until the game sends its settings (player, 2026-12-10: it flashed at start). */
    val clock: Boolean = false,
    /** One screen: OFF = only the game, no companion (OneScreen.kt). */
    val sidePanel: Boolean = true,
)

data class Marker(val x: Int, val y: Int, val kind: String)

/** A fresh unlock for the 2nd screen's card. [steam]: 0 going to Steam, 1 already on Steam, 2 not signed in. */
data class AchUnlock(val seq: Int, val name: String, val desc: String, val icon: String, val steam: Int)

/** One line of dialogue the player has read (asat-parts 3d). [conv] changes with each conversation. */
/** [icon]: IconSet index the game drew in the name box (`\i[n]`), 0 = none. */
data class Line(val id: Int, val conv: String, val speaker: String, val face: String, val text: String, val choice: Boolean = false, val icon: Int = 0, val self: Boolean = false)

data class Battle(val turn: Int, val order: List<Turn>, val input: Input?)

data class Turn(val kind: String, val id: Int, val name: String, val now: Boolean)

/**
 * What the game is asking for: kind = party | command | skill | item | enemy | actor.
 * [cols]: the game window's columns (ISAT: commands 4, skills and items 2), so the bottom screen
 * lays rows out the way the D-pad moves through them.
 */
data class Input(val kind: String, val rows: List<Row>, val index: Int, val canBack: Boolean, val actor: String, val cols: Int = 1)
data class Row(val label: String, val on: Boolean, val icon: Int?, val count: Int?, val text: String)

data class Member(
    val actorId: Int,
    val name: String,
    val level: Int,
    val hp: Int,
    val mhp: Int,
    val dead: Boolean,
    val toNext: Int,
    val params: List<Int>,
    val slots: List<Slot>,
    /** Not one of the fighting members (the 5th, a fun extra in the game: no real level or stats). */
    val extra: Boolean = false,
    /** The game menu's portrait for this member, e.g. img/menus/faces/<folder>/Actor_1 (no .png). */
    val art: String = "",
)

data class Slot(val slot: Int, val label: String, val item: Gear?, val options: List<Gear>, val locked: Boolean)
data class Gear(val kind: String, val id: Int, val name: String, val icon: Int, val text: String)
data class Preview(val actorId: Int, val slot: Int, val kind: String, val id: Int, val params: List<Int>)

/** POCKET tab (asat-parts 3b2): one of the game's Pockets categories, with its label and order. */
data class PocketCat(val label: String, val items: List<PocketItem>)

/**
 * [kind] i / w / a. [use]: "use" (from POCKET), "menu" (only from the game's own Pockets: it
 * starts a game event), "battle" (battle only), "" (not used). [all] = works on the whole party.
 * [worn] = who wears it (gear the game's Pockets lists too), else ""; [wornBy] = their actor ids.
 */
data class PocketItem(
    val kind: String, val id: Int, val name: String, val count: Int, val icon: Int, val text: String,
    val use: String, val all: Boolean, val worn: String = "", val wornBy: List<Int> = emptyList(),
)

/** What an item used from POCKET did: [results] = member name to HP gained. [seq] counts uses. */
data class PocketUse(val seq: Int, val ok: Boolean, val item: String, val results: List<Pair<String, Int>>)

/** Seen part of the current map: rows of ' ' unseen, '.' floor, '#' wall. */
data class MapLayout(val id: Int, val w: Int, val h: Int, val rows: List<String>)

class AsatBridge(
    private val pad: ThorPad,
    private val gameDir: String,
    private val onQuit: () -> Unit,
    private val onSpeed: (Double) -> Unit,
    private val onRumble: (ms: Int, amplitude: Int) -> Unit,
    private val onUnlock: () -> Unit,
) {
    private val game = Game.at(gameDir) ?: Game.ISAT

    /** Which game this is ([Game.id]), for the few patches that differ (asat.game). */
    @JavascriptInterface
    fun game(): String = game.id

    /** The achievement list for the Achievements screen (AchievementList.json). */
    @JavascriptInterface
    fun achievements(): String = AchievementList.json(gameDir)

    /** A change in the page's size or scale (asat-parts "asat-view-log"), for [ViewLog]. */
    @JavascriptInterface
    fun viewLog(line: String) = ViewLog.add("js", line)

    /** The game just unlocked an achievement here: send it to Steam when signed in. */
    @JavascriptInterface
    fun achievementUnlocked() = onUnlock()

    /** One rumble pulse (asat-parts 3f): length in ms, strength 1–255. */
    @JavascriptInterface
    fun rumble(ms: Int, amplitude: Int) = onRumble(ms.coerceIn(20, 1000), amplitude.coerceIn(1, 255))

    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state
    private val _map = MutableStateFlow<MapLayout?>(null)
    val map: StateFlow<MapLayout?> = _map
    private val _backlog = MutableStateFlow<List<Line>>(emptyList())
    val backlog: StateFlow<List<Line>> = _backlog

    @JavascriptInterface
    fun pushBacklog(json: String) {
        val a = try { JSONArray(json) } catch (e: Exception) { return }
        _backlog.value = a.objects().map { Line(it.optInt("id"), it.optString("conv"), it.optString("speaker"), it.optString("face"), it.optString("text"), it.optBoolean("choice"), it.optInt("icon"), it.optBoolean("self")) }
    }

    private val _pockets = MutableStateFlow<List<PocketCat>>(emptyList())
    val pockets: StateFlow<List<PocketCat>> = _pockets
    private val _used = MutableStateFlow<PocketUse?>(null)
    val used: StateFlow<PocketUse?> = _used

    /** The bag changed (asat-parts 3b2): the game's Pockets categories with what's in them. */
    @JavascriptInterface
    fun pushPockets(json: String) {
        val a = try { JSONArray(json) } catch (e: Exception) { return }
        _pockets.value = a.objects().map { c ->
            PocketCat(c.optString("label"), c.optJSONArray("items").objects().map {
                PocketItem(it.optString("kind"), it.optInt("id"), it.optString("name"), it.optInt("count"),
                    it.optInt("icon"), it.optString("text"), it.optString("use"), it.optBoolean("all"), it.optString("worn"),
                    it.optJSONArray("wornBy").ints())
            })
        }
    }

    /** An item used from POCKET (asat.useItem), or refused (ok = false, the game buzzed). */
    @JavascriptInterface
    fun pocketUsed(json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        _used.value = PocketUse((_used.value?.seq ?: 0) + 1, o.optBoolean("ok"), o.optString("item"),
            o.optJSONArray("results").objects().map { it.optString("name") to it.optInt("hp") })
    }

    /** One screen (OneScreen.kt): 0 = there is a 2nd screen, else [OneScreenLayout.mode]. */
    @Volatile var oneScreenMode = 0

    /** Asked once while the page loads (asat-parts 1b0). */
    @JavascriptInterface
    fun oneScreen(): Int = oneScreenMode

    @JavascriptInterface
    fun padState(): String = pad.state()

    @JavascriptInterface
    fun appVersion(): String = BuildConfig.VERSION_NAME

    /** The game asked to exit (title "Quit", or SceneManager.terminate). */
    @JavascriptInterface
    fun quit() = onQuit()

    /** The speed the game actually runs at. */
    @JavascriptInterface
    fun speedApplied(speed: Double) = onSpeed(speed)

    @JavascriptInterface
    fun pushMap(json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        val rows = o.optJSONArray("rows") ?: return
        _map.value = MapLayout(o.optInt("id"), o.optInt("w"), o.optInt("h"), (0 until rows.length()).map { rows.optString(it) })
    }

    @JavascriptInterface
    fun push(json: String) {
        val o = try { JSONObject(json) } catch (e: Exception) { return }
        _state.value = GameState(
            scene = o.optString("scene").ifEmpty { null },
            inBattle = o.optBoolean("inBattle"),
            gold = o.optInt("gold"),
            battle = o.optJSONObject("battle")?.let(::parseBattle),
            mapId = o.optInt("mapId"),
            player = o.optJSONArray("player")?.let { Triple(it.optInt(0), it.optInt(1), it.optInt(2, 2)) },
            party = o.optJSONArray("party").objects().map(::parseMember),
            paramNames = o.optJSONArray("paramNames").strings(),
            canGear = o.optBoolean("canGear"),
            preview = o.optJSONObject("preview")?.let { p ->
                Preview(p.optInt("actorId"), p.optInt("slot"), p.optString("kind"), p.optInt("id"), p.optJSONArray("params").ints())
            },
            story = o.optBoolean("story"),
            opts = o.optJSONObject("opts")?.let {
                Opts(it.optInt("scenes", 2), it.optInt("markers", 1) != 0, it.optInt("clock", 1) != 0,
                    it.optInt("sidePanel", 1) != 0)
            } ?: Opts(),
            marks = o.optJSONArray("marks")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { Marker(it.optInt(0), it.optInt(1), it.optString(2)) }
            } ?: emptyList(),
            dimIdle = o.optInt("dimIdle"),
            activeAt = o.optLong("activeAt"),
            achUnlock = o.optJSONObject("achUnlock")?.let {
                AchUnlock(it.optInt("seq"), it.optString("name"), it.optString("desc"), it.optString("icon"), it.optInt("steam"))
            },
            updates = _state.value.updates + 1,
        )
    }

    private fun parseBattle(b: JSONObject) = Battle(
        turn = b.optInt("turn"),
        order = b.optJSONArray("order").objects().map { Turn(it.optString("kind"), it.optInt("id"), it.optString("name"), it.optBoolean("now")) },
        input = b.optJSONObject("input")?.let { i ->
            Input(
                kind = i.optString("kind"),
                rows = i.optJSONArray("rows").objects().map { r ->
                    Row(
                        label = r.optString("label"),
                        on = r.optBoolean("on"),
                        icon = if (r.has("icon")) r.optInt("icon") else null,
                        count = if (r.has("count")) r.optInt("count") else null,
                        text = r.optString("text"),
                    )
                },
                index = i.optInt("index"),
                canBack = i.optBoolean("canBack"),
                actor = i.optString("actor"),
                cols = i.optInt("cols", 1).coerceIn(1, 4),
            )
        },
    )

    private fun parseMember(m: JSONObject) = Member(
        actorId = m.optInt("actorId"),
        name = m.optString("name"),
        level = m.optInt("level"),
        hp = m.optInt("hp"),
        mhp = m.optInt("mhp", 1),
        dead = m.optBoolean("dead"),
        toNext = m.optInt("toNext"),
        extra = m.optBoolean("extra"),
        art = m.optString("art"),
        params = m.optJSONArray("params").ints(),
        slots = m.optJSONArray("slots").objects().map { s ->
            Slot(
                slot = s.optInt("slot"),
                label = s.optString("label"),
                item = s.optJSONObject("item")?.let(::parseGear),
                options = s.optJSONArray("options").objects().map(::parseGear),
                locked = s.optBoolean("locked"),
            )
        },
    )

    private fun parseGear(g: JSONObject) = Gear(g.optString("kind"), g.optInt("id"), g.optString("name"), g.optInt("icon"), g.optString("text"))
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { optInt(it) }
private fun JSONArray?.floats(): List<Float> = if (this == null) emptyList() else (0 until length()).map { optDouble(it, 1.0).toFloat() }
private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
