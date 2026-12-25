package com.clipverse.app.feature.glam

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which list is open in the camera. */
enum class GlamSheet { BEAUTY, GLAM, HIDE, VOICE }

private enum class GlamTab(val label: String) { LOOKS("Looks"), LIPS("Lipstick"), JEWELS("Jewellery"), SMOOTH("Smooth") }

/** The drawn pictures of the lists: made once, off the main thread, kept while the app runs. */
internal object GlamThumbs {
    private val map = mutableStateMapOf<String, ImageBitmap>()
    operator fun get(k: String) = map[k]
    suspend fun load(k: String, make: () -> android.graphics.Bitmap) { if (map[k] == null) map[k] = withContext(Dispatchers.Default) { make().asImageBitmap() } }
}

@Composable
fun GlamPanel(
    sheet: GlamSheet, s: GlamSettings, onChange: (GlamSettings) -> Unit,
    voice: VoiceStyle, onVoice: (VoiceStyle) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color(0xD9100B1C))
            // taps between the pictures must not reach the camera behind the list
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(top = 10.dp, bottom = 12.dp)
    ) {
        when (sheet) {
            GlamSheet.BEAUTY -> { Head("Beauty", onClose); BeautyDials(s, onChange) }
            GlamSheet.GLAM -> GlamLists(s, onChange, onClose)
            GlamSheet.HIDE -> HideList(s, onChange, onClose)
            GlamSheet.VOICE -> VoiceList(voice, onVoice, onClose)
        }
    }
}

@Composable
private fun Head(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        CloseArrow(onClose)
    }
}

@Composable
private fun CloseArrow(onClose: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.KeyboardArrowDown, "Close list", tint = Color.White, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun GlamLists(s: GlamSettings, onChange: (GlamSettings) -> Unit, onClose: () -> Unit) {
    var tab by remember { mutableStateOf(GlamTab.LOOKS) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlamTab.entries.forEach { t ->
            val on = t == tab
            Text(t.label, color = if (on) Color.White else Color(0xAAFFFFFF), fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { tab = t }.background(if (on) Color(0x33FFFFFF) else Color.Transparent).padding(horizontal = 11.dp, vertical = 8.dp))
        }
        Spacer(Modifier.weight(1f)); CloseArrow(onClose)
    }
    if (s.hiding) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Hide My Face is on, so makeup is not shown.", color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
            Text("Show my face", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(CvColors.Gradient).clickable { onChange(s.copy(hide = HideStyle.OFF)) }.padding(horizontal = 18.dp, vertical = 9.dp))
        }
        return
    }
    when (tab) {
        GlamTab.LOOKS -> Tiles(Glam.looks.map { Tile("look_" + it.id, it.name) { GlamArt.lookThumb(it, 168) } }, "look_" + s.lookId) { k ->
            // a new look brings its own lipstick and jewellery
            onChange(s.copy(lookId = k.removePrefix("look_"), shadeId = "look", jewelId = "look"))
        }
        GlamTab.LIPS -> LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(Glam.shades, key = { it.id }) { l ->
                val on = s.shadeId == l.id
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(58.dp).clickable { onChange(s.copy(shadeId = l.id)) }.semantics { contentDescription = "Lipstick " + l.name; selected = on }) {
                    Box(Modifier.size(52.dp).clip(CircleShape).border(if (on) 3.dp else 1.dp, if (on) CvColors.Pink else Color(0x55FFFFFF), CircleShape).padding(6.dp), contentAlignment = Alignment.Center) {
                        when (l.id) {
                            "off" -> Icon(Icons.Filled.Block, null, tint = Color.White, modifier = Modifier.size(26.dp))
                            "look" -> Box(Modifier.fillMaxSize().clip(CircleShape).background(if (s.look.lipA > 0f) Color(s.look.lip or (0xFF shl 24)) else Color(0x33FFFFFF)))
                            else -> Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(l.rgb or (0xFF shl 24))))
                        }
                    }
                    Label(if (l.id == "look") "From look" else l.name, on)
                }
            }
        }
        GlamTab.JEWELS -> Tiles(Glam.jewels.map { j -> Tile("jewel_" + j.id, if (j.id == "look") "From look" else j.name) { jewelThumb(j) } }, "jewel_" + s.jewelId) { k -> onChange(s.copy(jewelId = k.removePrefix("jewel_"))) }
        GlamTab.SMOOTH -> Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Dial("Smooth skin", s.smooth) { onChange(s.copy(smooth = it)) }
            Dial("Makeup strength", s.makeup / 1.2f) { onChange(s.copy(makeup = it * 1.2f)) }
        }
    }
}

/** How strong everything is: for the camera and for photos. */
@Composable
fun BeautyDials(s: GlamSettings, onChange: (GlamSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp)) {
        if (!s.filter.none) Dial("Filter", s.filterMix) { onChange(s.copy(filterMix = it)) }
        if (s.hiding) Text("Hide My Face is on, so only the colours can be changed.", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        else {
            Dial("Smooth skin", s.smooth) { onChange(s.copy(smooth = it)) }
            Dial("Bright skin", s.bright) { onChange(s.copy(bright = if (kotlin.math.abs(it - .5f) < .03f) .5f else it)) }
            Text("Reset", color = Color(0xCCFFFFFF), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(14.dp)).clickable { onChange(s.copy(filterMix = 1f, smooth = GlamSettings.SMOOTH, bright = .5f)) }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}

@Composable
private fun Dial(name: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Color.White, fontSize = 13.sp, modifier = Modifier.width(118.dp))
        Slider(value.coerceIn(0f, 1f), onChange, modifier = Modifier.weight(1f).semantics { contentDescription = name },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = CvColors.Pink, inactiveTrackColor = Color(0x44FFFFFF)))
        Text("${(value.coerceIn(0f, 1f) * 100).toInt()}", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
    }
}

@Composable
private fun HideList(s: GlamSettings, onChange: (GlamSettings) -> Unit, onClose: () -> Unit) {
    Head("Hide My Face", onClose)
    Tiles(HideStyle.entries.map { h -> Tile("hide_" + h.name, h.label) { GlamArt.hideThumb(h, 168) } }, "hide_" + s.hide.name) { k -> onChange(s.copy(hide = HideStyle.valueOf(k.removePrefix("hide_")))) }
    Text("Works for up to 2 faces near the camera. When no face is found, the whole picture is hidden. Watch your video once before you post it.",
        color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

@Composable
private fun VoiceList(voice: VoiceStyle, onVoice: (VoiceStyle) -> Unit, onClose: () -> Unit) {
    Head("Voice", onClose)
    LazyRow(Modifier.padding(top = 4.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(VoiceStyle.entries) { v ->
            val on = v == voice
            Column(Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x26FFFFFF))).clickable { onVoice(v) }
                .semantics { selected = on }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                Text(v.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(v.hint, color = Color(0xCCFFFFFF), fontSize = 12.sp)
            }
        }
    }
    Text("The voice is changed when the recording is finished.", color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

private class Tile(val key: String, val name: String, val make: () -> android.graphics.Bitmap)

@Composable
private fun Tiles(list: List<Tile>, chosen: String, onPick: (String) -> Unit) {
    LaunchedEffect(list.first().key) { list.forEach { GlamThumbs.load(it.key, it.make) } }
    val state = rememberLazyListState((list.indexOfFirst { it.key == chosen } - 2).coerceAtLeast(0))
    LazyRow(Modifier.padding(top = 8.dp), state = state, contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.key }) { t ->
            val on = t.key == chosen
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(70.dp).clickable { onPick(t.key) }.semantics { contentDescription = t.name; selected = on }) {
                Box(Modifier.size(66.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x26FFFFFF)).border(if (on) 3.dp else 0.dp, if (on) CvColors.Pink else Color.Transparent, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    GlamThumbs[t.key]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().padding(if (on) 3.dp else 0.dp).clip(RoundedCornerShape(if (on) 15.dp else 18.dp))) }
                    if (t.key.endsWith("_none") || t.key == "hide_OFF") Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Block, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                }
                Label(t.name, on)
            }
        }
    }
}

@Composable
private fun Label(text: String, on: Boolean) = Text(text, color = if (on) Color.White else Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))

private fun jewelThumb(j: Jewel): android.graphics.Bitmap {
    val b = android.graphics.Bitmap.createBitmap(168, 168, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
    c.drawColor(if (j.id == "look" || j.id == "none") 0xFF3A2E52.toInt() else 0xFFF3D9CB.toInt())
    val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
    fun put(id: String, l: Float, t: Float, w: Float, h: Float) { val i = GlamArt.bitmap(id); c.drawBitmap(i, null, android.graphics.RectF(l, t, l + w, t + h), p); i.recycle() }
    if (j.id == "look") { put("tikka_ruby", 52f, 4f, 64f, 128f); return b }
    when {
        j.tikka != null && j.ear != null -> { put(j.ear, 6f, 22f, 68f, 136f); put(j.tikka, 84f, 6f, 76f, 152f) }
        j.ear != null -> { put(j.ear, 14f, 14f, 70f, 140f); put(j.ear, 84f, 14f, 70f, 140f) }
        j.tikka != null -> put(j.tikka, 44f, 4f, 80f, 160f)
    }
    return b
}
