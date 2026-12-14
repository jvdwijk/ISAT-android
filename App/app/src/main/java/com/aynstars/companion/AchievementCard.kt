package com.aynstars.companion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A new achievement, dropped in over whatever the 2nd screen shows (Omori Dual Space's deed
 * card): icon, name, description, and where it stands with Steam. Leaves after 6 s.
 */
@Composable
fun AchievementCard(u: AchUnlock) {
    val y = remember { Animatable(-1f) }
    var icon by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(u.icon) {
        icon = withContext(Dispatchers.IO) {
            runCatching { AchievementList.icon(u.icon)?.let { android.graphics.BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }.getOrNull()
        }
    }
    LaunchedEffect(Unit) {
        y.animateTo(0f, tween(380))
        delay(6000)
        y.animateTo(-1.4f, tween(320))
    }
    Box(Modifier.fillMaxSize().padding(top = 14.dp), contentAlignment = Alignment.TopCenter) {
        Panel(
            Modifier.fillMaxWidth(0.86f).graphicsLayer { translationY = y.value * (size.height + 14.dp.toPx()) },
            selected = true,
            padding = 10.dp,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val bmp = icon
                if (bmp != null) Image(bmp, null, Modifier.size(64.dp))
                else Text("✦", fontSize = 40.sp, modifier = Modifier.size(64.dp).padding(top = 4.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("ACHIEVEMENT UNLOCKED", color = Dim, fontSize = 11.sp, letterSpacing = 2.sp)
                    Text(u.name, fontSize = 17.sp)
                    if (u.desc.isNotBlank()) Text(u.desc, color = Dim, fontSize = 13.sp)
                    Text(
                        when (u.steam) {
                            0 -> "Going to Steam"
                            1 -> "Already on your Steam account"
                            else -> "Not sent to Steam: sign in on the setup screen"
                        },
                        color = if (u.steam == 2) Dim else Good, fontSize = 11.sp,
                    )
                }
            }
        }
    }
}
