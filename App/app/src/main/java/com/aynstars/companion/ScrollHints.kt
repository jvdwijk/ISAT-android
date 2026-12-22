package com.aynstars.companion

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * "▲ more" / "▼ more" on the edges of a list that runs past the screen (ported from Omori Dual
 * Space 0.6.42, player's pick 2026-12-23). Shown only while there is more that way; the whole
 * strip is tappable and scrolls 75% of what's visible.
 *
 * [fade]: the list's own solid background (a black window): the edge fades into it and the words
 * sit on the fade. null: the list sits on a busier background (stars, panels), so the words go in
 * a small black box with a white frame.
 */
@Composable
internal fun BoxScope.MoreEdges(
    canUp: Boolean,
    canDown: Boolean,
    viewport: () -> Int,
    scrollBy: suspend (Float) -> Unit,
    fade: Color? = null,
) {
    val scope = rememberCoroutineScope()
    fun go(dir: Int) = scope.launch { scrollBy(dir * viewport() * 0.75f) }
    if (canUp) Edge(Alignment.TopCenter, "▲ more", fade) { go(-1) }
    if (canDown) Edge(Alignment.BottomCenter, "▼ more", fade) { go(1) }
}

@Composable
internal fun BoxScope.MoreEdges(state: LazyListState, fade: Color? = null) = MoreEdges(
    state.canScrollBackward, state.canScrollForward,
    { state.layoutInfo.viewportSize.height }, { state.animateScrollBy(it) }, fade,
)

@Composable
internal fun BoxScope.MoreEdges(state: LazyGridState, fade: Color? = null) = MoreEdges(
    state.canScrollBackward, state.canScrollForward,
    { state.layoutInfo.viewportSize.height }, { state.animateScrollBy(it) }, fade,
)

@Composable
internal fun BoxScope.MoreEdges(state: ScrollState, fade: Color? = null) = MoreEdges(
    state.canScrollBackward, state.canScrollForward,
    { state.viewportSize }, { state.animateScrollBy(it) }, fade,
)

@Composable
private fun BoxScope.Edge(align: Alignment, label: String, fade: Color?, onTap: () -> Unit) {
    val top = align == Alignment.TopCenter
    if (fade != null) {
        Box(
            Modifier.align(align).fillMaxWidth().height(34.dp)
                .background(Brush.verticalGradient(if (top) listOf(fade, Color.Transparent) else listOf(Color.Transparent, fade)))
                .clickable(onClick = onTap),
            contentAlignment = align,
        ) { Text(label, color = Ink, fontSize = 11.sp) }
    } else {
        Text(
            label, color = Ink, fontSize = 12.sp,
            modifier = Modifier.align(align).padding(vertical = 4.dp)
                .background(Night).border(1.5.dp, Ink).clickable(onClick = onTap)
                .padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}
