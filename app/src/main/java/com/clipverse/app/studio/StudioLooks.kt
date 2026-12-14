package com.clipverse.app.studio

import com.clipverse.app.feature.proeditor.filterDefs
import java.io.File

/* The colour filters of the app (and imported .cube files) as tables the Renderer can use. */
object StudioLooks {
    private class Ready(val lut: Lut3d, val vignette: Float)

    private val cache = HashMap<String, Ready?>()

    /** Category -> filter names, in the app's order. */
    fun categories(): List<Pair<String, List<String>>> =
        listOf("Movie" to MOVIE_LOOKS.toList()) + filterDefs.mapNotNull { it.look?.let { look -> look.cat to it.name } }.distinctBy { it.second }
            .groupBy({ it.first }, { it.second }).toList()

    @Synchronized
    private fun find(name: String): Ready? = cache.getOrPut(name) {
        if (name.startsWith("lut:")) {
            runCatching { parseCube(File(name.removePrefix("lut:")).readText()) }.getOrNull()?.let { Ready(it, 0f) }
        } else if (name in MOVIE_LOOKS) {
            val dark = name == "Cold Horror" || name == "War Film" || name == "Silent Film" || name == "Day for Night"
            Ready(Lut3d.from(25) { r, g, b -> movieColor(name, r, g, b) }, if (dark) 0.35f else 0f)
        } else {
            filterDefs.firstOrNull { it.name == name }?.look?.let { look ->
                Ready(Lut3d.from(25) { r, g, b -> look.applyPixel(r, g, b, 1f, 0f) }, look.vignette)
            }
        }
    }

    fun apply(name: String, amount: Float, px: IntArray, w: Int, h: Int) {
        val ready = find(name) ?: return
        applyLook(px, w, h, ready.lut, amount, ready.vignette)
    }
}
