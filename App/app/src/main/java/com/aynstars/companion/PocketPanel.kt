package com.aynstars.companion

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
 * categories, labels and order (asat.js 3b2). A list in the battle list's 2 columns (icon,
 * name, count), like the game's own Pockets; tap a row for its description below. Items the
 * game's menu can use on someone get USE buttons (the same rules as the menu, asat.useItem);
 * items that start a game event when used stay in the game's own Pockets (player's pick).
 * Gear is view only (worn gear is listed too, like the game's Pockets): changing it is PARTY's job.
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state = grid) {
                    items(cat.items, key = { "${it.kind}${it.id}" }) { it ->
                        val key = "${it.kind}${it.id}"
                        Cursor(key == picked, Modifier.fillMaxWidth().height(58.dp), { picked = if (picked == key) null else key }, pad = 12.dp) {
                            Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                                if (it.icon > 0) { GameIcon(it.icon, 24.dp); Spacer(Modifier.width(6.dp)) }
                                Text(it.name, color = Ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                if (it.worn.isNotEmpty()) Text("  worn", color = Dim, fontSize = 13.sp)
                                else if (it.count > 1) Text("  ×${it.count}", color = Dim, fontSize = 14.sp)
                            }
                        }
                    }
                }
                MoreEdges(grid, fade = Night)
            }
        }
        if (item != null) Detail(item, party, canUse, used, use)
    }
}

/** The picked row: name, the game's description, and what can be done with it here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Detail(it: PocketItem, party: List<Member>, canUse: Boolean, used: PocketUse?, use: (Int, Int) -> Unit) {
    // Only answers to a use made while this row is open (not an old one from before).
    val startSeq = remember(it.kind, it.id) { used?.seq ?: 0 }
    var note by remember(it.kind, it.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(used?.seq) {
        val u = used ?: return@LaunchedEffect
        if (u.seq <= startSeq) return@LaunchedEffect
        note = if (!u.ok) "That wouldn't do anything right now." else u.results.joinToString(" · ") { (n, hp) ->
            if (hp > 0) "$n +$hp HP" else n
        }.ifEmpty { "Used." }
        delay(3000)
        note = null
    }
    GameWindow(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(it.name + if (it.count > 1) "  ×${it.count}" else "", color = Ink, fontSize = 16.sp)
            if (it.text.isNotBlank()) Text(it.text, color = Dim, fontSize = 14.sp)
            when {
                it.kind != "i" -> Text((if (it.worn.isNotEmpty()) "Worn by ${it.worn}. " else "") + "Gear: change it in PARTY.", color = Faint, fontSize = 13.sp)
                it.use == "menu" -> Text("Use it from the game's Pockets.", color = Faint, fontSize = 13.sp)
                it.use == "battle" -> Text("Battle only.", color = Faint, fontSize = 13.sp)
                it.use != "use" -> {}
                !canUse -> Text("Can be used when you're free on the map.", color = Faint, fontSize = 13.sp)
                it.all -> UseButton("USE ON EVERYONE") { use(it.id, 0) }
                else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in party) UseButton(if (m.extra) m.name.uppercase() else "${m.name.uppercase()} ${m.hp}/${m.mhp}") { use(it.id, m.actorId) }
                }
            }
            note?.let { n -> Text(n, color = if (used?.ok == true) Good else Bad, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun UseButton(text: String, onClick: () -> Unit) {
    Text(
        text, color = Ink, fontSize = 14.sp, maxLines = 1,
        modifier = Modifier.border(1.dp, Ink).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
