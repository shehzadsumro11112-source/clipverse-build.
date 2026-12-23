package com.clipverse.app.studio

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File

/*
 * Fonts for titles and captions: the built-in ones, "Nastaleeq" (Noto Nastaliq Urdu, free OFL licence,
 * shipped in assets/fonts) and fonts the user imports from the phone (.ttf / .otf), such as Jameel Noori Nastaleeq.
 */


object Fonts {
    private var app: Context? = null
    private val cache = HashMap<String, Typeface>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun folder(context: Context) = studioFolder(context, "fonts")

    /** Imported fonts, newest first. */
    fun imported(context: Context): List<String> =
        (folder(context).listFiles() ?: emptyArray()).filter { it.isFile }.sortedByDescending { it.lastModified() }
            .map { FONT_FILE + it.name.substringBeforeLast('.') }

    fun all(context: Context): List<String> = FONTS.toList() + NASTALEEQ + imported(context)

    /** What the user sees for a font name. */
    fun label(font: String) = if (font.startsWith(FONT_FILE)) font.removePrefix(FONT_FILE) else font

    private fun fileOf(context: Context, font: String): File? {
        val name = font.removePrefix(FONT_FILE)
        return (folder(context).listFiles() ?: emptyArray()).firstOrNull { it.name.substringBeforeLast('.') == name }
    }

    /** The typeface of a Nastaleeq or imported font, or null for the built-in ones (and a font file that is gone). */
    fun special(font: String, bold: Boolean): Typeface? {
        val context = app ?: return null
        if (font != NASTALEEQ && !font.startsWith(FONT_FILE)) return null
        val key = font + (if (bold) "|b" else "")
        synchronized(cache) {
            cache[key]?.let { return it }
            val face = try {
                if (font == NASTALEEQ) {
                    // the font has its own weights: real bold, not a smeared one
                    if (Build.VERSION.SDK_INT >= 26) Typeface.Builder(context.assets, "fonts/NotoNastaliqUrdu.ttf")
                        .setFontVariationSettings("'wght' " + (if (bold) 700 else 400)).build()
                    else Typeface.createFromAsset(context.assets, "fonts/NotoNastaliqUrdu.ttf")
                } else {
                    val file = fileOf(context, font) ?: return null
                    val plain = Typeface.createFromFile(file)
                    if (bold) Typeface.create(plain, Typeface.BOLD) else plain
                }
            } catch (e: Exception) {
                android.util.Log.e("ClipVerse", "font $font", e)
                null
            } ?: return null
            cache[key] = face
            return face
        }
    }

    /** Copies a font file from the phone; returns its font name, or null when it is not a font Android can use. */
    fun import(context: Context, uri: Uri): String? {
        // a file address has no name column: then the name comes from the address itself
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Font"
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0)
            }
        } catch (e: Exception) {
            // keep the name from the address
        }
        val ext = name.substringAfterLast('.', "ttf").lowercase().let { if (it == "otf") "otf" else "ttf" }
        val base = name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(48).ifEmpty { "Font" }
        val target = File(folder(context), "$base.$ext")
        val temp = File(folder(context), ".incoming")
        context.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
        val ok = try {
            Typeface.createFromFile(temp)
            // Android gives back the normal font for a file it cannot read on some versions: check the file starts like a font
            val head = temp.inputStream().use { s -> ByteArray(4).also { s.read(it) } }
            val tag = String(head, Charsets.ISO_8859_1)
            tag == "OTTO" || tag == "true" || tag == "ttcf" || (head[0].toInt() == 0 && head[1].toInt() == 1 && head[2].toInt() == 0 && head[3].toInt() == 0)
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            temp.delete()
            return null
        }
        target.delete()
        temp.renameTo(target)
        synchronized(cache) { cache.keys.filter { it.startsWith(FONT_FILE + base) }.forEach { cache.remove(it) } }
        return FONT_FILE + base
    }
}

internal const val PICK_FONT = 18
private var fontChosen: ((String) -> Unit)? = null

/** Every font, shown in its own letters, and "Import font" for a .ttf / .otf from the phone (like Jameel Noori Nastaleeq). */
internal fun StudioActivity.fontPicker(current: String, onPick: (String) -> Unit) {
    val fonts = Fonts.all(this)
    val names = fonts.map { (if (it == current) "✓ " else "    ") + Fonts.label(it) + if (it == NASTALEEQ) "  (Urdu Nastaliq)" else "" } +
        "＋ Import font (.ttf / .otf)…"
    list("Font", names.toTypedArray()) { i ->
        if (i < fonts.size) onPick(fonts[i])
        else {
            fontChosen = onPick
            val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            intent.addCategory(android.content.Intent.CATEGORY_OPENABLE)
            intent.type = "*/*"
            intent.putExtra(android.content.Intent.EXTRA_MIME_TYPES, arrayOf("font/ttf", "font/otf", "font/sfnt",
                "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream"))
            try {
                startActivityForResult(intent, PICK_FONT)
            } catch (e: Exception) {
                toast("No file picker found")
            }
        }
    }
}

internal fun StudioActivity.fontResult(resultCode: Int, data: android.content.Intent?) {
    val then = fontChosen
    fontChosen = null
    val uri = data?.data ?: return
    if (resultCode != android.app.Activity.RESULT_OK) return
    val app = applicationContext
    busy("Import font") {
        val name = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Fonts.import(app, uri) }
            ?: throw IllegalStateException("This file is not a font Android can use. Pick a .ttf or .otf file.")
        toast(Fonts.label(name) + " added")
        then?.invoke(name)
    }
}
