package com.aynstars.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * POCKET (PLAN step 6, player 2026-12-23): what the game's Pockets menu holds, by its own
 * categories, labels and order (asat-parts 3b2). A list in the battle list's 2 columns (icon,
 * name, count), like the game's own Pockets; tap a row for its description below. Items the
 * game's menu can use on someone get a card per fighting member (the same rules as the menu,
 * asat.useItem); items that start a game event when used stay in the game's own Pockets
 * (player's pick). Gear is view only, listed by who wears it, then the spare ones (0.1.36):
 * changing it is PARTY's job.
 */
@Composable
fun PocketPanel(
    cats: List<PocketCat>,
    party: List<Member>,
    canUse: Boolean,
    used: PocketUse?,
    use: (id: Int, actorId: Int) -> Unit,
) {
    if (cats.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("✦", color = Dim, fontSize = 28.sp) }
        return
    }
    var catIndex by rememberSaveable { mutableStateOf(0) }
    val cat = cats[catIndex.coerceIn(0, cats.lastIndex)]
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val item = cat.items.firstOrNull { "${it.kind}${it.id}" == picked }
    val gear = cat.items.isNotEmpty() && cat.items.all { it.kind != "i" }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            if (LocalNarrow.current) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cats.forEachIndexed { i, c ->
                val on = i == catIndex
                Text(
                    (if (on) "✦ " else "  ") + c.label.uppercase(),
                    color = if (on) Ink else Dim, fontSize = 14.sp, maxLines = 1,
                    modifier = Modifier.clickable { catIndex = i; picked = null }.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        GameWindow(Modifier.fillMaxWidth().weight(1f)) {
            if (cat.items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing here.", color = Dim, fontSize = 15.sp) }
            } else Box {
                val grid = rememberLazyGridState()
                val toggle = { key: String -> picked = if (picked == key) null else key }
                LazyVerticalGrid(GridCells.Fixed(if (LocalNarrow.current) 1 else 2), Modifier.fillMaxSize(), state = grid) {
                    if (!gear) {
                        items(cat.items, key = { "${it.kind}${it.id}" }) { ItemRow(it, picked, toggle, showWorn = true) }
                    } else {
                        // By person, in party order, then the spare ones (not worn, count > 0).
                        for (m in party) {
                            val worn = cat.items.filter { m.actorId in it.wornBy }
                            if (worn.isEmpty()) continue
                            item(key = "h${m.actorId}", span = { GridItemSpan(maxLineSpan) }) { GroupHeader(m.name) }
                            items(worn, key = { "${m.actorId}:${it.kind}${it.id}" }) { ItemRow(it, picked, toggle, showWorn = false) }
                        }
                        val spare = cat.items.filter { it.count > 0 }
                        if (spare.isNotEmpty()) {
                            item(key = "hspare", span = { GridItemSpan(maxLineSpan) }) { GroupHeader("NOT WORN") }
                            items(spare, key = { "spare:${it.kind}${it.id}" }) { ItemRow(it, picked, toggle, showWorn = false, spare = true) }
                        }
                    }
                }
                MoreEdges(grid, fade = Night)
            }
        }
        if (item != null) Detail(item, party.filter { !it.extra }, canUse, used, use)
    }
}

@Composable
private fun GroupHeader(name: String) {
    Text(
        "✦ " + name.uppercase(), color = Dim, fontSize = 13.sp, letterSpacing = 2.sp,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun ItemRow(it: PocketItem, picked: String?, toggle: (String) -> Unit, showWorn: Boolean, spare: Boolean = false) {
    val key = "${it.kind}${it.id}"
    Cursor(key == picked, Modifier.fillMaxWidth().height(58.dp), { toggle(key) }, pad = 12.dp) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            if (it.icon > 0) { GameIcon(it.icon, 24.dp); Spacer(Modifier.width(6.dp)) }
            Text(it.name, color = Ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            when {
                showWorn && it.worn.isNotEmpty() -> Text("  worn", color = Dim, fontSize = 13.sp)
                (spare || it.worn.isEmpty()) && it.count > 1 -> Text("  ×${it.count}", color = Dim, fontSize = 14.sp)
            }
        }
    }
}

/**
 * The picked row: name, the game's description, and what can be done with it here.
 * Readability (player, 0.1.36: the text was hard to read): the description in near-white at
 * 16 sp with room between lines, the box at most 45 % of the panel and scrolling inside.
 */
@Composable
private fun Detail(it: PocketItem, fighters: List<Member>, canUse: Boolean, used: PocketUse?, use: (Int, Int) -> Unit) {
    // Only answers to a use made while this row is open (not an old one from before). The answer
    // shows inside the card that was tapped (or beside USE ON EVERYONE) for 3 s, so nothing
    // moves (player, 0.1.37: a line below pushed everything up).
    val startSeq = remember(it.kind, it.id) { used?.seq ?: 0 }
    var tapped by remember(it.kind, it.id) { mutableStateOf(0) }
    var shown by remember(it.kind, it.id) { mutableStateOf<PocketUse?>(null) }
    LaunchedEffect(used?.seq) {
        val u = used ?: return@LaunchedEffect
        if (u.seq <= startSeq) return@LaunchedEffect
        shown = u
        delay(3000)
        shown = null
    }
    /** What the last use did to [m]: text and whether it worked, or null. */
    fun answer(m: Member): Pair<String, Boolean>? {
        val u = shown ?: return null
        if (!u.ok) return if (tapped == m.actorId) "No effect" to false else null
        val hp = u.results.firstOrNull { r -> r.first == m.name }?.second ?: return null
        return (if (hp > 0) "+$hp HP" else "Used") to true
    }
    val scroll = rememberScrollState()
    GameWindow(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
        Box {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (it.icon > 0) { GameIcon(it.icon, 28.dp); Spacer(Modifier.width(8.dp)) }
                    Text(it.name, color = Ink, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    if (it.count > 1) Text("×${it.count}", color = Dim, fontSize = 15.sp)
                }
                if (it.text.isNotBlank()) Text(it.text, color = Ink.copy(alpha = 0.9f), fontSize = 16.sp, lineHeight = 23.sp)
                when {
                    it.kind != "i" -> Hint((if (it.worn.isNotEmpty()) "Worn by ${it.worn}. " else "") + "Change gear in PARTY.")
                    it.use == "menu" -> Hint("Use it from the game's Pockets.")
                    it.use == "battle" -> Hint("Battle only.")
                    it.use != "use" -> {}
                    !canUse -> Hint("Can be used when you're free on the map.")
                    it.all -> Row(verticalAlignment = Alignment.CenterVertically) {
                        UseButton("USE ON EVERYONE") { tapped = 0; use(it.id, 0) }
                        val u = shown
                        if (u != null) Text(
                            if (!u.ok) "No effect" else u.results.filter { r -> r.second > 0 }.joinToString("  ") { r -> "${r.first} +${r.second}" }.ifEmpty { "Used" },
                            color = if (u.ok) Good else Bad, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                    else -> for (row in if (LocalNarrow.current) fighters.chunked(2) else listOf(fighters)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (m in row) MemberCard(m, answer(m), Modifier.weight(1f)) { tapped = m.actorId; use(it.id, m.actorId) }
                        }
                    }
                }
            }
            MoreEdges(scroll, fade = Night)
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = Dim, fontSize = 14.sp)

/**
 * One fighting member to use the item on: name, HP bar and HP. Full HP (or knocked out) shows
 * dimmed; a tap still asks the game, which answers "No effect" when nothing changes. [answer]
 * (the last use's result) takes the HP line's place for a moment, at full brightness.
 */
@Composable
private fun MemberCard(m: Member, answer: Pair<String, Boolean>?, modifier: Modifier, onClick: () -> Unit) {
    val dim = if (m.hp >= m.mhp || m.dead) 0.5f else 1f
    val share = if (m.mhp > 0) (m.hp.toFloat() / m.mhp).coerceIn(0f, 1f) else 0f
    Column(
        modifier.border(1.dp, Ink.copy(alpha = dim)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(m.name.uppercase(), color = Ink.copy(alpha = dim), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().height(6.dp).background(Faint)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(share).background((if (m.dead) Bad else Ink).copy(alpha = dim)))
        }
        if (answer != null) Text(answer.first, color = if (answer.second) Good else Bad, fontSize = 13.sp, maxLines = 1)
        else Text(if (m.dead) "KO" else "${m.hp} / ${m.mhp}", color = Dim.copy(alpha = dim), fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun UseButton(text: String, onClick: () -> Unit) {
    Text(
        text, color = Ink, fontSize = 15.sp, maxLines = 1,
        modifier = Modifier.border(1.dp, Ink).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
