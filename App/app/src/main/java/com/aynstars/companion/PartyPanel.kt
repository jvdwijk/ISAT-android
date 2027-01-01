package com.aynstars.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A gear choice the player is looking at (before EQUIP). id 0 = take it off. */
private data class Choice(val actorId: Int, val slot: Int, val kind: String, val id: Int)

/**
 * Party tab, laid out like the game's menu (player's pick, 2026-12-12): one tall card per
 * fighting member with the menu's own portrait, name, LV and HP; the non-fighting extra as a
 * small card below. Tap a card for its page: big portrait, stats and gear (tap a slot to see
 * what fits, tap an item for the game's stat preview, EQUIP to put it on).
 */
@Composable
fun PartyPanel(s: GameState, open: Int, onOpen: (Int) -> Unit, preview: (Int, Int, String, Int) -> Unit, equip: (Int, Int, String, Int) -> Unit) {
    if (s.party.isEmpty()) return
    // open: actorId of the open page, 0 = the cards (kept by CompanionScreen: swipes flip it, 0.2.0)
    val m = s.party.firstOrNull { it.actorId == open }
    if (m == null) Cards(s.party) { onOpen(it) } else Page(s, m, onBack = { onOpen(0) }, onFlip = { onOpen(it) }, preview, equip)
}

@Composable
private fun Cards(party: List<Member>, onOpen: (Int) -> Unit) {
    val fighters = party.filter { !it.extra }
    val extras = party.filter { it.extra }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The narrow panel: two by two, else all in one row.
        for (row in if (LocalNarrow.current) fighters.chunked(2) else listOf(fighters)) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in row) MemberCard(p, Modifier.weight(1f).fillMaxHeight()) { onOpen(p.actorId) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tap someone for stats and gear.", fontSize = 12.sp, color = Dim, modifier = Modifier.weight(1f))
            for (p in extras) ExtraCard(p) { onOpen(p.actorId) }
        }
    }
}

/** What's behind the portrait: white in In Stars and Time's menu, black in the prologue's. */
private val Member.paper get() = if (art.startsWith("img/SumRndmDde/")) Night else Ink

/** Portrait on the game's own colour, name / LV / HP on a black band, like the menu's actor huds. */
@Composable
private fun MemberCard(p: Member, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.border(1.dp, Ink).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(p.paper)) {
            MenuArt(p.art, Modifier.fillMaxSize())
            if (p.dead) Box(Modifier.fillMaxSize().background(Night.copy(alpha = 0.55f)))
        }
        Column(Modifier.fillMaxWidth().background(Night).padding(horizontal = 8.dp, vertical = 6.dp)) {
            // Long names get smaller instead of cut off: 11 letters fit at 16 sp (the font is fixed-width).
            val size = (16f * 11 / p.name.length.coerceAtLeast(11)).coerceAtLeast(10f)
            Text(p.name.uppercase(), fontSize = size.sp, lineHeight = 20.sp, color = if (p.dead) Dim else Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            HpBar(p.hp.toFloat() / p.mhp.coerceAtLeast(1))
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("HP ${p.hp}/${p.mhp}", fontSize = 11.sp, color = Dim, maxLines = 1, modifier = Modifier.weight(1f))
                Text("LV${p.level}", fontSize = 12.sp, color = Dim)
            }
        }
    }
}

/** The one who tags along: no level, no HP, just a small card (player, 2026-12-12). */
@Composable
private fun ExtraCard(p: Member, onClick: () -> Unit) {
    Row(Modifier.height(84.dp).border(1.dp, Ink).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        // Their menu art is a small figure on a big empty canvas: zoom in on it.
        Box(Modifier.size(84.dp).background(Ink).clipToBounds()) {
            MenuArt(p.art, Modifier.fillMaxSize().graphicsLayer { scaleX = 2.4f; scaleY = 2.4f }, Alignment.Center)
        }
        Column(Modifier.background(Night).fillMaxHeight().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
            Text("and ${p.name.uppercase()}!", fontSize = 16.sp)
            Text("tagging along", fontSize = 11.sp, color = Dim)
        }
    }
}

/** One member's page: big portrait left, stats and gear right, ◂ ▸ to flip like the game's L/R. */
@Composable
private fun Page(
    s: GameState, m: Member, onBack: () -> Unit, onFlip: (Int) -> Unit,
    preview: (Int, Int, String, Int) -> Unit, equip: (Int, Int, String, Int) -> Unit,
) {
    val i = s.party.indexOfFirst { it.actorId == m.actorId }
    if (LocalNarrow.current) {
        NarrowPage(m, onBack, flip = { step -> onFlip(s.party[(i + step + s.party.size) % s.party.size].actorId) }) {
            key(m.actorId) { Detail(s, m, preview, equip) }
        }
        return
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth(0.36f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.fillMaxWidth().heightIn(min = 52.dp), padding = 10.dp, onClick = onBack) {
                Text("◂ ALL", fontSize = 16.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterStart))
            }
            Box(Modifier.fillMaxWidth().weight(1f).border(1.dp, Ink).background(m.paper).clipToBounds()) {
                val zoom = if (m.extra) 2.4f else 1f
                MenuArt(m.art, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom }, BiasAlignment(0f, if (m.extra) 0f else -0.2f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(Modifier.weight(1f).heightIn(min = 52.dp), padding = 10.dp, onClick = {
                    onFlip(s.party[(i - 1 + s.party.size) % s.party.size].actorId)
                }) { Text("◂", fontSize = 20.sp, modifier = Modifier.align(Alignment.Center)) }
                Panel(Modifier.weight(1f).heightIn(min = 52.dp), padding = 10.dp, onClick = {
                    onFlip(s.party[(i + 1) % s.party.size].actorId)
                }) { Text("▸", fontSize = 20.sp, modifier = Modifier.align(Alignment.Center)) }
            }
        }
        Panel(Modifier.weight(1f).fillMaxHeight(), padding = 8.dp) {
            key(m.actorId) { Detail(s, m, preview, equip) }
        }
    }
}

/** The page in the narrow panel: buttons, a low portrait, then stats and gear below it. */
@Composable
private fun NarrowPage(m: Member, onBack: () -> Unit, flip: (Int) -> Unit, detail: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.weight(1f).height(48.dp), padding = 8.dp, onClick = onBack) {
                Text("◂ ALL", fontSize = 16.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterStart))
            }
            for ((step, sign) in listOf(-1 to "◂", 1 to "▸")) Panel(Modifier.size(64.dp, 48.dp), padding = 8.dp, onClick = { flip(step) }) {
                Text(sign, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
            }
        }
        Box(Modifier.fillMaxWidth().height(170.dp).border(1.dp, Ink).background(m.paper).clipToBounds()) {
            val zoom = if (m.extra) 2.4f else 1f
            MenuArt(m.art, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom }, BiasAlignment(0f, if (m.extra) 0f else -0.2f))
        }
        Panel(Modifier.fillMaxWidth().weight(1f), padding = 8.dp) { detail() }
    }
}

@Composable
private fun Detail(s: GameState, m: Member, preview: (Int, Int, String, Int) -> Unit, equip: (Int, Int, String, Int) -> Unit) {
    var openSlot by remember { mutableIntStateOf(-1) }
    var choice by remember { mutableStateOf<Choice?>(null) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(m.name.uppercase(), fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (!m.extra) Text("LV ${m.level}", fontSize = 13.sp, color = Dim)
        }
        if (m.extra) {
            Text("Doesn't fight: no level or stats to watch.", fontSize = 11.sp, color = Dim)
        } else {
            Text(
                "HP ${m.hp}/${m.mhp}" + if (m.toNext > 0) "   NEXT LV ${m.toNext} EXP" else "",
                fontSize = 11.sp, color = Dim,
            )
        }
        // Stats, with the preview's change next to each while a choice is open.
        val pv = choice?.let { c -> s.preview?.takeIf { it.actorId == c.actorId && it.slot == c.slot && it.kind == c.kind && it.id == c.id } }
        if (!m.extra) for ((i, name) in s.paramNames.withIndex()) {
            val now = m.params.getOrNull(i) ?: continue
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name.uppercase(), fontSize = 11.sp, color = Dim, modifier = Modifier.width(90.dp))
                Text("$now", fontSize = 12.sp)
                val after = pv?.params?.getOrNull(i)
                if (after != null && after != now) {
                    Text("  → $after", fontSize = 12.sp, color = if (after > now) Good else Bad)
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        for (slot in m.slots) {
            SlotRow(slot, open = openSlot == slot.slot) {
                openSlot = if (openSlot == slot.slot) -1 else slot.slot
                choice = null
            }
            if (openSlot == slot.slot) {
                if (!s.canGear) {
                    Text("Gear can change once you're free to walk.", fontSize = 10.sp, color = Dim)
                }
                for (g in slot.options) {
                    val c = Choice(m.actorId, slot.slot, g.kind, g.id)
                    val on = choice == c
                    Panel(Modifier.fillMaxWidth().padding(start = 12.dp), selected = on, padding = 5.dp, onClick = {
                        choice = c
                        preview(c.actorId, c.slot, c.kind, c.id)
                    }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GameIcon(g.icon, 16.dp)
                                Spacer(Modifier.width(4.dp))
                                Text(g.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (on && g.text.isNotEmpty()) Text(g.text, fontSize = 10.sp, color = Dim, maxLines = 3)
                        }
                    }
                }
                if (slot.options.isEmpty()) Text("Nothing else fits here.", fontSize = 10.sp, color = Dim, modifier = Modifier.padding(start = 12.dp))
                val c = choice
                if (c != null && c.slot == slot.slot && s.canGear && !slot.locked) {
                    Panel(Modifier.padding(start = 12.dp), padding = 7.dp, onClick = {
                        equip(c.actorId, c.slot, c.kind, c.id)
                        choice = null
                    }) { Text("EQUIP", fontSize = 13.sp) }
                }
            }
        }
    }
    MoreEdges(scroll)
    }
}

@Composable
private fun SlotRow(slot: Slot, open: Boolean, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), selected = open, padding = 5.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(slot.label.uppercase(), fontSize = 10.sp, color = Dim, modifier = Modifier.width(80.dp), maxLines = 1)
            slot.item?.let { GameIcon(it.icon, 16.dp); Spacer(Modifier.width(4.dp)) }
            Text(slot.item?.name ?: "—", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (slot.locked) Text("🔒", fontSize = 10.sp)
            else if (slot.options.isNotEmpty()) Text(if (open) "▴" else "▾", fontSize = 12.sp, color = Dim)
        }
    }
}

@Composable
private fun HpBar(rate: Float) {
    Box(Modifier.fillMaxWidth().height(5.dp).background(Faint)) {
        Box(Modifier.fillMaxWidth(rate.coerceIn(0f, 1f)).height(5.dp).background(Ink))
    }
}
