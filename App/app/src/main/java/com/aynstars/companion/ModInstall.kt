package com.aynstars.companion

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * ADD MOD / REMOVE on the MODS page (0.1.17). The player picks a downloaded ZIP or an unzipped
 * folder with Android's own picker; we copy the part from its `www` folder on into
 * `mods/<name>/www`. Only plain file copies: nothing in a mod is run here (the game loads it
 * later, only while the mod is ON).
 *
 * Copies go to a hidden `.adding-…` folder first and are renamed when complete, so a failed or
 * cancelled copy never shows up as a half mod.
 */
object ModInstall {
    private const val TAG = "ASAT-mods"
    /** Total unpacked size limit; the widescreen mod is about 60 MB. */
    private const val MAX_BYTES = 1L shl 30
    /** Files the loader never uses from a mod (see ModLayer.NEVER). */
    private val IGNORED = setOf("index.html", "js/main.js", "js/plugins.js")

    class Result(val name: String?, val message: String)

    fun addZip(ctx: Context, gameDir: String, uri: Uri): Result {
        val display = displayName(ctx, uri) ?: "mod.zip"
        // Pass 1: entry names only, to find where www starts.
        val names = ArrayList<String>()
        open(ctx, uri).use { zipEntries(it) { name, _ -> names += name } }
        val prefix = wwwPrefix(names) ?: return Result(null, "No www folder in \"$display\", so it isn't an RPG Maker mod for this game. Nothing was copied.")
        val name = freeName(gameDir, nameFrom(prefix, display.removeSuffix(".zip").removeSuffix(".ZIP")))
        return copyInto(gameDir, name) { _, add ->
            open(ctx, uri).use { zipEntries(it) { entry, input -> if (entry.startsWith(prefix)) add(entry.removePrefix(prefix), input) } }
        }
    }

    fun addFolder(ctx: Context, gameDir: String, tree: Uri): Result {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val rootName = docName(ctx, root) ?: "mod"
        val files = ArrayList<Pair<String, Uri>>()
        walk(ctx, tree, DocumentsContract.getTreeDocumentId(tree), "", files)
        // The picked folder itself may be the www folder.
        val all = if (rootName == "www") files.map { ("www/" + it.first) to it.second } else files
        val prefix = wwwPrefix(all.map { it.first }) ?: return Result(null, "No www folder in \"$rootName\", so it isn't an RPG Maker mod for this game. Nothing was copied.")
        val name = freeName(gameDir, nameFrom(prefix, rootName))
        return copyInto(gameDir, name) { _, add ->
            for ((path, doc) in all) if (path.startsWith(prefix)) open(ctx, doc).use { add(path.removePrefix(prefix), it) }
        }
    }

    /** Deletes a mod's folder (only folders directly inside mods/) and forgets its ON state. */
    fun remove(ctx: Context, gameDir: String, name: String): Boolean {
        val dir = Mods.modsDir(gameDir)
        val f = File(dir, name)
        if (name.isEmpty() || name.contains('/') || name.startsWith(".") || f.canonicalFile.parentFile != dir.canonicalFile) return false
        Mods.setOn(ctx, name, false)
        val ok = f.deleteRecursively()
        Log.i(TAG, "removed $name: $ok")
        return ok
    }

    // ---- copying ----

    private fun copyInto(gameDir: String, name: String, fill: (File, (String, InputStream) -> Unit) -> Unit): Result {
        val dir = Mods.modsDir(gameDir).apply { mkdirs() }
        val tmp = File(dir, ".adding-" + System.currentTimeMillis())
        val www = File(tmp, "www")
        var bytes = 0L
        var count = 0
        val ignored = LinkedHashSet<String>()
        return try {
            fill(www) { rel, input ->
                if (rel.isEmpty() || rel.endsWith("/")) return@fill
                if (!safe(rel)) throw IllegalStateException("unsafe path in mod: $rel")
                if (rel.lowercase() in IGNORED) ignored += rel
                val out = File(www, rel)
                if (!out.canonicalPath.startsWith(www.canonicalPath + "/")) throw IllegalStateException("unsafe path in mod: $rel")
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        bytes += n
                        if (bytes > MAX_BYTES) throw IllegalStateException("bigger than 1 GB")
                        o.write(buf, 0, n)
                    }
                }
                count++
            }
            if (count == 0) throw IllegalStateException("its www folder is empty")
            val final = File(dir, name)
            if (!tmp.renameTo(final)) throw IllegalStateException("couldn't finish the copy")
            Log.i(TAG, "added $name: $count files, ${bytes / 1024} KB")
            val extra = if (ignored.isEmpty()) "" else " Its ${ignored.joinToString()} ${if (ignored.size == 1) "is" else "are"} not used by this app (the app starts the game itself)."
            Result(name, "Added \"$name\" ($count files). It starts OFF: turn it ON to use it.$extra")
        } catch (e: Exception) {
            Log.w(TAG, "add failed", e)
            tmp.deleteRecursively()
            Result(null, "Couldn't add the mod: ${e.message ?: e.javaClass.simpleName}. Nothing was kept.")
        }
    }

    internal fun safe(rel: String) = !rel.startsWith("/") && !rel.contains('\\') && rel.split('/').none { it == ".." || it == "." }

    /** The path up to and including the shallowest `www/` folder, e.g. "16x9 Widescreen/www/". */
    internal fun wwwPrefix(paths: List<String>): String? = paths
        .mapNotNull { p ->
            val parts = p.split('/')
            val i = parts.indexOfFirst { it.equals("www", ignoreCase = true) }
            if (i >= 0 && i < parts.size - 1) parts.take(i + 1).joinToString("/") + "/" else null
        }
        .minByOrNull { it.count { c -> c == '/' } }

    /** The folder holding www if there is one ("Some Mod/www/" -> "Some Mod"), else the zip/folder name. */
    internal fun nameFrom(prefix: String, fallback: String): String {
        val parts = prefix.trimEnd('/').split('/')
        val raw = if (parts.size >= 2) parts[parts.size - 2] else fallback
        val clean = raw.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.').take(40)
        return clean.ifEmpty { "mod" }
    }

    private fun freeName(gameDir: String, base: String): String {
        val dir = Mods.modsDir(gameDir)
        if (!File(dir, base).exists()) return base
        var i = 2
        while (File(dir, "$base-$i").exists()) i++
        return "$base-$i"
    }

    // ---- reading what the picker gave us ----

    private fun open(ctx: Context, uri: Uri): InputStream =
        ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("can't open the file")

    private fun zipEntries(input: InputStream, each: (String, InputStream) -> Unit) {
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) each(e.name.replace('\\', '/'), z)
                z.closeEntry()
            }
        }
    }

    private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun docName(ctx: Context, doc: Uri): String? = runCatching {
        ctx.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun walk(ctx: Context, tree: Uri, docId: String, path: String, out: MutableList<Pair<String, Uri>>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1)
                val p = if (path.isEmpty()) name else "$path/$name"
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(ctx, tree, id, p, out)
                else out += p to DocumentsContract.buildDocumentUriUsingTree(tree, id)
                if (out.size > 20000) throw IllegalStateException("too many files")
            }
        }
    }
}
