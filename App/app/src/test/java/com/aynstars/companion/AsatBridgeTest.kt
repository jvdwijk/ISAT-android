package com.aynstars.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The JSON contract between asat-parts and the app: what the page sends (shapes as asat-parts builds
 * them, see the tests in test/) becomes the app's state. Made-up people and items only.
 */
class AsatBridgeTest {
    private fun bridge() = AsatBridge(ThorPad(), "/nowhere", {}, {}, { _, _ -> }, {})

    @Test fun mapState() {
        val b = bridge()
        b.push("""{"scene":"Scene_Map","inBattle":false,"opts":{"scenes":1,"markers":0,"clock":1},
            "dimIdle":5,"activeAt":1230000,"gold":42,"battle":null,"story":true,"player":[3,4,8],"mapId":5,
            "marks":[[1,2,"save"],[3,4,"talk"]],"party":[],"paramNames":["Max HP"],"canGear":true,"preview":null}""")
        val s = b.state.value
        assertEquals("Scene_Map", s.scene)
        assertEquals(Opts(1, false, true), s.opts)
        assertEquals(5, s.dimIdle)
        assertEquals(1230000L, s.activeAt)
        assertEquals(42, s.gold)
        assertTrue(s.story)
        assertEquals(Triple(3, 4, 8), s.player)
        assertEquals(listOf(Marker(1, 2, "save"), Marker(3, 4, "talk")), s.marks)
        assertEquals(listOf("Max HP"), s.paramNames)
        assertTrue(s.canGear)
        assertNull(s.battle)
    }

    @Test fun beforeTheSettingsAreReadTheClockStaysHidden() {
        val b = bridge()
        b.push("""{"scene":"Scene_Boot","inBattle":false,"opts":null}""")
        assertEquals(Opts(), b.state.value.opts)
        assertFalse(b.state.value.opts.clock)
    }

    @Test fun battleRows() {
        val b = bridge()
        b.push("""{"scene":"Scene_Battle","inBattle":true,"battle":{"turn":2,
            "order":[{"kind":"actor","id":2,"name":"Bo","now":true},{"kind":"enemy","id":0,"name":"Blob","now":false}],
            "input":{"kind":"skill","rows":[{"label":"Spin","on":false,"icon":30,"text":"Hits twice."},{"label":"","on":false}],
            "index":1,"cols":9,"canBack":true,"actor":"Bo"}}}""")
        val battle = b.state.value.battle!!
        assertEquals(2, battle.turn)
        assertEquals(listOf(Turn("actor", 2, "Bo", true), Turn("enemy", 0, "Blob", false)), battle.order)
        val input = battle.input!!
        assertEquals("skill", input.kind)
        assertEquals(Row("Spin", false, 30, null, "Hits twice."), input.rows[0])
        assertEquals(Row("", false, null, null, ""), input.rows[1]) // an empty slot: no icon, no count
        assertEquals(4, input.cols) // at most 4 columns
        assertTrue(input.canBack)
    }

    @Test fun partyAndGear() {
        val b = bridge()
        b.push("""{"scene":"Scene_Map","party":[{"actorId":1,"art":"img/menus/Actor_1","name":"Ana","level":4,"hp":30,"mhp":40,
            "dead":false,"toNext":120,"extra":false,"params":[10,15,10,10,10],
            "slots":[{"slot":0,"label":"Hand","item":{"kind":"w","id":1,"name":"Stick","icon":20,"text":"Pointy."},
            "options":[{"kind":"w","id":2,"name":"Club","icon":21,"text":"Heavy."}],"locked":false}]}],
            "preview":{"actorId":1,"slot":0,"kind":"w","id":2,"params":[10,19,10,8,10]}}""")
        val ana = b.state.value.party.single()
        assertEquals("Ana", ana.name)
        assertEquals(listOf(10, 15, 10, 10, 10), ana.params)
        assertEquals(Gear("w", 1, "Stick", 20, "Pointy."), ana.slots[0].item)
        assertEquals(listOf(Gear("w", 2, "Club", 21, "Heavy.")), ana.slots[0].options)
        assertEquals(Preview(1, 0, "w", 2, listOf(10, 19, 10, 8, 10)), b.state.value.preview)
    }

    @Test fun eachPushCountsAsAnUpdate() {
        val b = bridge()
        b.push("""{"scene":"Scene_Map"}""")
        b.push("""{"scene":"Scene_Map"}""")
        assertEquals(2L, b.state.value.updates)
    }

    @Test fun brokenJsonKeepsTheLastState() {
        val b = bridge()
        b.push("""{"scene":"Scene_Map","gold":7}""")
        b.push("{oops")
        b.pushMap("not json")
        b.pushBacklog("[")
        assertEquals(7, b.state.value.gold)
        assertNull(b.map.value)
        assertEquals(emptyList<Line>(), b.backlog.value)
    }

    @Test fun backlogLines() {
        val b = bridge()
        b.pushBacklog("""[{"id":1,"conv":"m5:7:1","speaker":"Ana","face":"A_happy_1[BUST]","icon":0,"text":"Hi.","self":true},
            {"id":2,"conv":"m5:7:1","speaker":"","face":"","text":"Yes","choice":true}]""")
        assertEquals(
            listOf(
                Line(1, "m5:7:1", "Ana", "A_happy_1[BUST]", "Hi.", choice = false, icon = 0, self = true),
                Line(2, "m5:7:1", "", "", "Yes", choice = true),
            ),
            b.backlog.value,
        )
    }

    @Test fun mapRows() {
        val b = bridge()
        b.pushMap("""{"id":5,"w":4,"h":2,"rows":["..# ","    "]}""")
        assertEquals(MapLayout(5, 4, 2, listOf("..# ", "    ")), b.map.value)
        b.pushMap("""{"id":6,"w":4,"h":2}""") // no rows: ignored
        assertEquals(5, b.map.value!!.id)
    }

    @Test fun pockets() {
        val b = bridge()
        b.pushPockets("""[{"label":"Snacks","items":[{"kind":"i","id":1,"name":"Apple","count":3,"icon":10,"text":"Crunchy.",
            "use":"use","all":false,"worn":"","wornBy":[]}]},{"label":"Gear","items":[{"kind":"a","id":1,"name":"Hat","count":1,
            "icon":21,"text":"Warm.","use":"","all":false,"worn":"Ana, Bo","wornBy":[1,2]}]}]""")
        val cats = b.pockets.value
        assertEquals(listOf("Snacks", "Gear"), cats.map { it.label })
        assertEquals(PocketItem("i", 1, "Apple", 3, 10, "Crunchy.", "use", false, "", emptyList()), cats[0].items[0])
        assertEquals(listOf(1, 2), cats[1].items[0].wornBy)
    }

    @Test fun eachPocketUseIsCounted() {
        val b = bridge()
        b.pocketUsed("""{"ok":true,"item":"Apple","results":[{"name":"Ana","hp":30}]}""")
        b.pocketUsed("""{"ok":false,"item":"Apple","results":[]}""")
        val used = b.used.value!!
        assertEquals(2, used.seq)
        assertFalse(used.ok)
        assertEquals(emptyList<Pair<String, Int>>(), used.results)
    }

    @Test fun rumbleIsClampedToWhatTheMotorTakes() {
        var got: Pair<Int, Int>? = null
        val b = AsatBridge(ThorPad(), "/nowhere", {}, {}, { ms, amp -> got = ms to amp }, {})
        b.rumble(5000, 999)
        assertEquals(1000 to 255, got)
        b.rumble(1, 0)
        assertEquals(20 to 1, got)
    }
}
