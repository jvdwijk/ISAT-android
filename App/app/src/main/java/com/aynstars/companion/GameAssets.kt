package com.aynstars.companion

import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The game's own files for the 2nd screen, read at runtime from the player's game folder.
 * Nothing from the game ships in the APK. ISAT's images are plain PNGs (no encryption).
 */
object GameAssets {
    @Volatile private var gameDir: String? = null
    @Volatile private var iconSet: ImageBitmap? = null

    /** Another folder than before (the other game): nothing of the first one stays. */
    @Synchronized
    fun init(dir: String) {
        if (dir == gameDir) return
        gameDir = dir
        iconSet = null
        fontCache = null
        faces.evictAll()
        arts.evictAll()
    }

    /** The game's UI font (VCR OSD Mono), or null if missing. */
    // Not lazy: the launcher can ask before the game folder is known; a miss isn't remembered.
    @Volatile private var fontCache: FontFamily? = null
    val font: FontFamily?
        get() {
            fontCache?.let { return it }
            val dir = gameDir ?: return null
            return runCatching {
                File(dir, "fonts/VCR_OSD_MONO_1.001.ttf").takeIf { it.isFile }
                    ?.let { FontFamily(Typeface.createFromFile(it)) }
            }.getOrNull()?.also { fontCache = it }
        }

    suspend fun iconSet(): ImageBitmap? {
        iconSet?.let { return it }
        val dir = gameDir ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(File(dir, "img/system/IconSet.png").path)?.asImageBitmap() }.getOrNull()
        }?.also { iconSet = it }
    }

    private val faces = android.util.LruCache<String, ImageBitmap>(24)

    /**
     * A face from img/faces. Busts (ISAT: one 396×376 image per file) are decoded at half size.
     * "name#i" is cell i of a standard face sheet (144 px cells, 4 a row); a sheet without a
     * cell (lines recorded before 0.0.23) shows cell 0.
     */
    suspend fun face(ref: String): ImageBitmap? {
        if (ref.isEmpty() || ref.contains('/') || ref.contains("..")) return null
        faces.get(ref)?.let { return it }
        val dir = gameDir ?: return null
        val name = ref.substringBefore('#')
        val cell = ref.substringAfter('#', "").toIntOrNull()
        return withContext(Dispatchers.IO) {
            runCatching {
                val file = File(dir, "img/faces/$name.png").path
                if (cell == null && name.contains("[BUST]", ignoreCase = true)) {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    return@runCatching BitmapFactory.decodeFile(file, opts)?.asImageBitmap()
                }
                val sheet = BitmapFactory.decodeFile(file) ?: return@runCatching null
                val c = cell ?: 0
                val x = (c % 4) * 144
                val y = (c / 4) * 144
                if (x + 144 > sheet.width || y + 144 > sheet.height) return@runCatching sheet.asImageBitmap()
                android.graphics.Bitmap.createBitmap(sheet, x, y, 144, 144).asImageBitmap()
            }.getOrNull()
        }?.also { faces.put(ref, it) }
    }

    private val arts = android.util.LruCache<String, ImageBitmap>(8)

    /** Where the menu portraits are: In Stars and Time, the prologue. */
    private val MENU_DIRS = listOf("img/menus/", "img/SumRndmDde/menu/")

    /** A menu portrait (~640×594 or 394×594, transparent), path as the game gave it. */
    suspend fun menuArt(path: String): ImageBitmap? {
        if (MENU_DIRS.none { path.startsWith(it) } || path.contains("..")) return null
        arts.get(path)?.let { return it }
        val dir = gameDir ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val want = File(path).name + ".png"
                val f = File(dir, "$path.png").takeIf { it.isFile }
                    // Match the file name whatever its case (the game's own calls mix them).
                    ?: File(dir, path).parentFile?.listFiles()?.firstOrNull { it.name.equals(want, true) }
                f?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
            }.getOrNull()
        }?.also { arts.put(path, it) }
    }
}

/** A member's portrait from the game's menu, cropped to fill [modifier]. */
@Composable
fun MenuArt(
    path: String,
    modifier: Modifier,
    align: androidx.compose.ui.Alignment = androidx.compose.ui.BiasAlignment(0f, -0.5f),
) {
    val img by produceState<ImageBitmap?>(null, path) { value = GameAssets.menuArt(path) }
    val bmp = img ?: return
    androidx.compose.foundation.Image(
        bmp, contentDescription = null, modifier = modifier,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = align,
    )
}

/** The speaker portrait of a dialogue line, as the game showed it. */
@Composable
fun GameFace(name: String, size: Dp) {
    val img by produceState<ImageBitmap?>(null, name) { value = GameAssets.face(name) }
    val bmp = img ?: return
    androidx.compose.foundation.Image(bmp, contentDescription = null, modifier = Modifier.size(size))
}

/** One 32×32 icon from img/system/IconSet.png (16 per row), drawn pixel-sharp. */
@Composable
fun GameIcon(index: Int, size: Dp = 20.dp) {
    val set by produceState<ImageBitmap?>(null) { value = GameAssets.iconSet() }
    val img = set ?: return
    if (index <= 0) return
    Canvas(Modifier.size(size)) {
        drawImage(
            img,
            srcOffset = IntOffset(index % 16 * 32, index / 16 * 32),
            srcSize = IntSize(32, 32),
            dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
            filterQuality = FilterQuality.None,
        )
    }
}
