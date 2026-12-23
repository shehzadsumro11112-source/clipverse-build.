package com.clipverse.app.feature.proeditor

import androidx.compose.material.icons.filled.Translate
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Panel = Color(0xFF1B1B27)
private val Accent = Color(0xFF7C5CFF)
private val Muted = Color(0xFF9A9AAE)

/** The 7 scrollable tabs from the design. */
enum class ToolTab(val label: String, val icon: ImageVector) {
    EDIT("Edit", Icons.Filled.ContentCut),
    AUDIO("Audio", Icons.Filled.MusicNote),
    TEXT("Text", Icons.Filled.TextFields),
    EFFECTS("Effects", Icons.Filled.AutoAwesome),
    OVERLAY("Overlay", Icons.Filled.Layers),
    CAPTIONS("Captions", Icons.Filled.ClosedCaption),
    FILTERS("Filters", Icons.Filled.Tune),
    ADJUST("Adjust", Icons.Filled.Brightness6),
    RATIO("Ratio", Icons.Filled.CropFree),
    AI("AI", Icons.Filled.SmartToy)
}

/** Black rounded toolbar. Selected tab = white icon/label + white underline, others grey (as in the design). */
@Composable
fun EditorBottomToolbar(selected: ToolTab, onSelect: (ToolTab) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF16161F))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 12.dp)
        ) {
            ToolTab.values().forEach { tab ->
                val active = tab == selected
                val tint = if (active) Color.White else Color(0xFF8E8E9C)
                Column(
                    Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).clickable { onSelect(tab) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(tab.icon, tab.label, tint = tint, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label, color = tint, fontSize = 11.sp, maxLines = 1, softWrap = false,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                    )
                    Box(Modifier.padding(top = 3.dp).width(26.dp).height(2.dp).background(if (active) Color.White else Color.Transparent))
                }
            }
        }
    }
}

/** Everything the option sheets can trigger. EditorScreen implements it. */
interface EditorActions {
    // Edit
    fun split(); fun trim(); fun speed(); fun volume(); fun toggleMute(); fun delete(); fun duplicate(); fun reverse()
    fun rotate(); fun crop(); fun addClip(); fun cover(); fun freeze()
    fun transform() {}
    fun animations() {}
    fun mask() {}
    fun effects() {}
    fun setCurve(v: Float) {}
    fun retouch() {}
    fun stabilize() {}
    fun slowmo() {}
    fun isolateVoice() {}
    // Audio
    fun musicLibrary(); fun extractAudio(); fun voiceover(); fun soundEffects(); fun textToSpeech()
    // Text + Captions
    fun addText(kind: TextKind)
    fun addTextPreset(p: TextPreset) {}
    fun setStyle(i: Int); fun setFont(i: Int); fun setColor(argb: Int?)
    fun autoCaptions(lang: CaptionLang)
    fun autoLyrics(lang: CaptionLang) {}
    fun translateCaptions(to: String) {}
    fun aiDub(voiceIndex: Int) {}
    fun captionPosition(y: Float); fun captionSize(f: Float); fun wordsPerCaption(n: Int)
    // Effects / Overlay
    fun openFilters(); fun toggleMirror(); fun transitions()
    fun templates(); fun autoReframe(); fun backgroundRemove(); fun clipFx(); fun beatSync()
    fun addSticker(emoji: String); fun addAnimatedSticker(emoji: String, loop: Int); fun gifSticker(); fun gifSearch(); fun stockMedia(); fun photoOverlay(); fun videoOverlay()
    // Filters
    fun setFilter(i: Int); fun setFilterIntensity(v: Float); fun importLut(); fun removeLut()
    // Adjust / AI
    fun setAdjust(kind: Int, v: Float); fun resetAdjust(); fun autoEnhance(); fun generateMedia()
}

private class Act(val label: String, val icon: ImageVector, val pro: Boolean = false, val onClick: () -> Unit)

/**
 * Bottom sheet for the chosen tab. The scrim is transparent so the preview stays visible
 * (important while moving the filter slider).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolSheet(tab: ToolTab, state: EditorState, isPro: Boolean, actions: EditorActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White, scrimColor = Color.Transparent) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(tab.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            when (tab) {
                ToolTab.EDIT -> ActionGrid(
                    listOf(
                        Act("Add clip", Icons.Filled.VideoLibrary, onClick = actions::addClip),
                        Act("Split", Icons.Filled.CallSplit, onClick = actions::split),
                        Act("Trim", Icons.Filled.Crop, onClick = actions::trim),
                        Act("Speed", Icons.Filled.Speed, onClick = actions::speed),
                        Act("Volume", Icons.Filled.VolumeUp, onClick = actions::volume),
                        Act("Mute", Icons.Filled.VolumeOff, onClick = actions::toggleMute),
                        Act("Delete", Icons.Filled.Delete, onClick = actions::delete),
                        Act("Duplicate", Icons.Filled.ContentCopy, onClick = actions::duplicate),
                        Act("Reverse", Icons.Filled.Replay, onClick = actions::reverse),
                        Act("Rotate", Icons.Filled.RotateRight, onClick = actions::rotate),
                        Act("Crop", Icons.Filled.CropFree, onClick = actions::crop),
                        Act("Freeze", Icons.Filled.PauseCircle, onClick = actions::freeze),
                        Act("Clip FX", Icons.Filled.AutoAwesome, pro = true, onClick = actions::clipFx),
                        Act("Cover", Icons.Filled.Image, onClick = actions::cover),
                        Act("Reframe 9:16", Icons.Filled.CropPortrait, pro = true, onClick = actions::autoReframe)
                    ),
                    isPro
                )
                ToolTab.AUDIO -> ActionGrid(
                    listOf(
                        Act("Music Library", Icons.Filled.LibraryMusic, onClick = actions::musicLibrary),
                        Act("Extract Audio", Icons.Filled.GraphicEq, pro = true, onClick = actions::extractAudio),
                        Act("Voiceover", Icons.Filled.Mic, onClick = actions::voiceover),
                        Act("Text to Speech", Icons.Filled.RecordVoiceOver, onClick = actions::textToSpeech),
                        Act("Sound Effects", Icons.Filled.Audiotrack, onClick = actions::soundEffects),
                        Act("Beat sync", Icons.Filled.GraphicEq, pro = true, onClick = actions::beatSync)
                    ),
                    isPro
                )
                ToolTab.TEXT -> TextOptions(state, isPro, actions)
                ToolTab.EFFECTS -> ActionGrid(
                    listOf(
                        Act("Filters", Icons.Filled.Tune, onClick = actions::openFilters),
                        Act(if (state.mirror) "Mirror ON" else "Mirror", Icons.Filled.Flip, onClick = actions::toggleMirror),
                        Act("Templates", Icons.Filled.AutoAwesomeMosaic, pro = true, onClick = actions::templates),
                        Act("BG Remove", Icons.Filled.PersonOff, pro = true, onClick = actions::backgroundRemove),
                        Act("Transitions", Icons.Filled.SwapHoriz, onClick = actions::transitions),
                        Act("Stock", Icons.Filled.VideoLibrary, onClick = actions::stockMedia)
                    ),
                    isPro
                )
                ToolTab.OVERLAY -> {
                    ActionGrid(
                        listOf(
                            Act("Photo", Icons.Filled.Image, onClick = actions::photoOverlay),
                            Act("GIF", Icons.Filled.Image, onClick = actions::gifSticker),
                            Act("Search GIFs", Icons.Filled.Image, onClick = actions::gifSearch),
                            Act("Video", Icons.Filled.VideoLibrary, onClick = actions::videoOverlay)
                        ),
                        isPro
                    )
                    SectionLabel("Sticker", Icons.Filled.EmojiEmotions)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        stickerEmojis.forEach { e ->
                            Text(e, fontSize = 30.sp, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF26263A)).clickable { actions.addSticker(e) }.padding(10.dp))
                        }
                    }
                    SectionLabel("Animated sticker", Icons.Filled.EmojiEmotions)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        animatedStickers.forEach { (e, loop) ->
                            Text(e, fontSize = 30.sp, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF26263A)).clickable { actions.addAnimatedSticker(e, loop) }.padding(10.dp))
                        }
                    }
                }
                ToolTab.CAPTIONS -> CaptionOptions(state, isPro, actions)
                ToolTab.FILTERS -> FilterOptions(state, actions)
                ToolTab.ADJUST -> AdjustOptions(state, actions)
                ToolTab.RATIO -> Unit
                ToolTab.AI -> ActionGrid(
                    listOf(
                        Act("Generate media", Icons.Filled.AutoAwesome, onClick = actions::generateMedia),
                        Act("Background", Icons.Filled.PersonOff, pro = true, onClick = actions::backgroundRemove)
                    ),
                    isPro
                )
            }
        }
    }
}

// ------------------------------------------------------------------ sheet pieces

@Composable
private fun ActionGrid(actions: List<Act>, isPro: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        actions.chunked(4).forEach { rowItems ->
            Row(Modifier.fillMaxWidth()) {
                rowItems.forEach { a ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = a.onClick).padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF26263A)), contentAlignment = Alignment.Center) {
                            Icon(a.icon, a.label, tint = Accent, modifier = Modifier.size(26.dp))
                            if (a.pro) {
                                Text(
                                    if (isPro) "PRO" else "\uD83D\uDD12",
                                    color = Color(0xFFFFC83D), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp)
                                )
                            }
                        }
                        Text(a.label, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp), maxLines = 1)
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) } // keep columns aligned
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, icon: ImageVector? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = Muted, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Text tab: write text, 10 styles, fonts, colours. Style/font/colour change the selected text item. */
@Composable
private fun TextOptions(state: EditorState, isPro: Boolean, actions: EditorActions) {
    val selected = state.texts.firstOrNull { it.id == state.selectedTextId && it.kind != TextKind.CAPTION }
    ActionGrid(listOf(Act("Add text", Icons.Filled.TextFields) { actions.addText(TextKind.TEXT) }), isPro)
    SectionLabel("Animated templates")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(textPresets) { _, p ->
            val st = textStyles[p.style.coerceIn(0, textStyles.lastIndex)]
            Column(
                Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF26263A)).clickable { actions.addTextPreset(p) }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    p.text, color = st.color, fontFamily = fontSpecs[p.font.coerceIn(0, fontSpecs.lastIndex)].compose,
                    fontWeight = if (st.bold) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp, maxLines = 1,
                    modifier = Modifier.background(st.bg ?: Color.Transparent, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
                )
                Text(p.name, color = Color(0xFF9A9AAE), fontSize = 10.sp, maxLines = 1)
            }
        }
    }
    SectionLabel("Templates")
    StyleRow(textStyles.drop(FIRST_TEMPLATE_STYLE), selected?.styleIndex?.minus(FIRST_TEMPLATE_STYLE), { actions.setStyle(it + FIRST_TEMPLATE_STYLE) }, named = true)
    SectionLabel("Styles")
    StyleRow(textStyles.take(FIRST_TEMPLATE_STYLE), selected?.styleIndex, actions::setStyle)
    if (selected != null && selected.kind == TextKind.TEXT) {
        SectionLabel("Curve")
        var cv by remember(selected.id) { mutableStateOf(selected.curve) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = cv, onValueChange = { cv = it; actions.setCurve(it) }, valueRange = -1f..1f,
                modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
            )
            Text(if (kotlin.math.abs(cv) < 0.03f) "Straight" else "${(cv * 100).toInt()}", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(60.dp).padding(start = 8.dp))
        }
    }
    SectionLabel("Fonts")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(fontSpecs) { i, f ->
            Text(
                f.name, fontFamily = f.compose, fontSize = 16.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .background(if (selected?.fontIndex == i) Accent else Color(0xFF26263A))
                    .clickable { actions.setFont(i) }.padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
    SectionLabel("Colors")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        textColors.forEach { c ->
            Box(Modifier.size(34.dp).clip(CircleShape).background(c).border(1.5.dp, Color(0x66FFFFFF), CircleShape).clickable { actions.setColor(c.toArgb()) })
        }
    }
}

@Composable
private fun StyleRow(styles: List<TextStyleSpec>, selectedIndex: Int?, onPick: (Int) -> Unit, named: Boolean = false) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(styles) { i, s ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(width = 74.dp, height = 46.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF26263A))
                        .then(if (selectedIndex == i) Modifier.border(2.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
                        .clickable { onPick(i) },
                    contentAlignment = Alignment.Center
                ) {
                    val g = s.gradient
                    Text(
                        if (s.upper) "AA" else "Aa", fontSize = 18.sp,
                        fontWeight = if (s.bold || named) FontWeight.Black else FontWeight.Normal,
                        fontStyle = if (s.italic) FontStyle.Italic else FontStyle.Normal,
                        style = if (g != null && g.size >= 2) androidx.compose.ui.text.TextStyle(brush = androidx.compose.ui.graphics.Brush.verticalGradient(g))
                            else androidx.compose.ui.text.TextStyle(color = s.color,
                                shadow = (s.glow ?: if (s.shadow || s.stroke != null) Color.Black else null)?.let { androidx.compose.ui.graphics.Shadow(it, blurRadius = 10f) }),
                        modifier = Modifier.background(s.bg ?: Color.Transparent).padding(horizontal = 6.dp)
                    )
                }
                if (named) Text(s.name, color = Muted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

/** Captions tab: Urdu / Roman Urdu / English, auto captions, 10 caption styles, manual captions. */
@Composable
private fun CaptionOptions(state: EditorState, isPro: Boolean, actions: EditorActions) {
    var lang by remember { mutableStateOf(CaptionLang.URDU) }
    val selected = state.texts.firstOrNull { it.id == state.selectedTextId && it.kind == TextKind.CAPTION }
    SectionLabel("Language")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CaptionLang.values().forEach { l ->
            Text(
                l.label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (l == lang) Accent else Color(0xFF26263A))
                    .clickable { lang = l }.padding(horizontal = 16.dp, vertical = 9.dp)
            )
        }
    }
    // Remove filler words (um, uh, hmm) from the auto captions; the choice is remembered
    val fillCtx = androidx.compose.ui.platform.LocalContext.current
    val fillPrefs = remember { fillCtx.getSharedPreferences("caption_usage", android.content.Context.MODE_PRIVATE) }
    var noFill by remember { mutableStateOf(fillPrefs.getBoolean("nofill", false)) }
    Text(
        (if (noFill) "✓ " else "") + "Remove filler words (um, uh)", fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50))
            .background(if (noFill) Accent else Color(0xFF26263A))
            .clickable { noFill = !noFill; fillPrefs.edit().putBoolean("nofill", noFill).apply() }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    )
    ActionGrid(
        listOf(
            Act("Auto Captions", Icons.Filled.AutoAwesome) { actions.autoCaptions(lang) },
            Act("By hand", Icons.Filled.Subtitles) { actions.addText(TextKind.CAPTION) }
        ),
        isPro
    )
    // AI tools (server): lyrics of the music, translate the captions, dub them with a voice
    var aiPanel by remember { mutableStateOf(0) }          // 0 none, 1 translate languages, 2 dub voices
    SectionLabel("AI tools")
    ActionGrid(
        listOf(
            Act("Auto Lyrics", Icons.Filled.LibraryMusic) { actions.autoLyrics(lang) },
            Act("Translate", Icons.Filled.Translate) { aiPanel = if (aiPanel == 1) 0 else 1 },
            Act("AI Dub", Icons.Filled.RecordVoiceOver) { aiPanel = if (aiPanel == 2) 0 else 2 }
        ),
        isPro
    )
    if (aiPanel == 1) {
        Text("Translate all captions to:", color = Muted, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("English", "Urdu", "Roman Urdu", "Hindi", "Arabic", "Punjabi", "Bengali", "Turkish", "Spanish", "French", "Indonesian", "Persian").forEach { l ->
                Text(l, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF26263A))
                        .clickable { aiPanel = 0; actions.translateCaptions(l) }.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
    }
    if (aiPanel == 2) {
        Text("The captions are spoken in their language and the video's own voice is muted.", color = Muted, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("AI Dream" to 0, "AI Adam" to 2, "AI Liam" to 3, "Phone voice (free)" to 1).forEach { (n, v) ->
                Text(n, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (v == 1) Color(0xFF26263A) else Accent)
                        .clickable { aiPanel = 0; actions.aiDub(v) }.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
    }
    SectionLabel("10 Caption Styles")
    StyleRow(captionStyles, (selected ?: state.texts.firstOrNull { it.kind == TextKind.CAPTION })?.styleIndex, actions::setStyle)
    SectionLabel("Words per caption")
    val curWords = state.texts.filter { it.kind == TextKind.CAPTION && it.groupId != 0L }.groupBy { it.groupId }.values
        .maxOfOrNull { g -> g.map { it.wordIndex }.distinct().size }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 2, 3).forEach { n ->
            Text("$n", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (curWords == n) Accent else Color(0xFF26263A))
                    .clickable { actions.wordsPerCaption(n) }.padding(horizontal = 22.dp, vertical = 9.dp))
        }
    }
    SectionLabel("Position")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Top" to 0.18f, "Middle" to 0.5f, "Bottom" to 0.82f).forEach { (n, y) ->
            Text(n, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF26263A)).clickable { actions.captionPosition(y) }.padding(horizontal = 16.dp, vertical = 9.dp))
        }
    }
    SectionLabel("Font size")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Small" to 0.05f, "Medium" to 0.07f, "Large" to 0.095f).forEach { (n, f) ->
            Text(n, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF26263A)).clickable { actions.captionSize(f) }.padding(horizontal = 16.dp, vertical = 9.dp))
        }
    }
}

/** Filters tab: 10 filters + intensity slider (Light <-> Strong). */
@Composable
fun AdjustOptions(state: EditorState, actions: EditorActions) {
    // CapCut order of the sliders; the last ones only go one way (0..1)
    listOf(
        "Brightness" to state.adjBrightness, "Contrast" to state.adjContrast, "Saturation" to state.adjSaturation,
        "Warmth" to state.adjWarmth, "Tint" to state.adjTint, "Hue" to state.adjHue,
        "Sharpen" to state.adjSharpen, "Highlights" to state.adjHighlights, "Shadows" to state.adjShadows,
        "Fade" to state.adjFade, "Vignette" to state.adjVignette, "Grain" to state.adjGrain
    ).forEachIndexed { i, (name, v) ->
        val oneWay = i == 6 || i >= 9
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Muted, fontSize = 12.sp, modifier = Modifier.width(78.dp))
            Slider(
                value = v, onValueChange = { actions.setAdjust(i, it) }, valueRange = if (oneWay) 0f..1f else -1f..1f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
            )
            Text("${(v * 100).toInt()}", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(34.dp))
        }
    }
    Row {
        Text("Auto", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { actions.autoEnhance() }.padding(6.dp))
        Text("Reset", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { actions.resetAdjust() }.padding(6.dp))
    }
}

@Composable
private fun FilterOptions(state: EditorState, actions: EditorActions) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val first = state.clips.firstOrNull()
    // a real frame of the user's video, so every filter tile shows what the filter does to THIS video
    val frame by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, first?.uri) {
        value = first?.let { ThumbnailStore.frame(ctx, it.uri, it.startMs) }
    }
    var cat by remember { mutableStateOf("All") }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        filterCategories.forEach { c ->
            Text(c, fontSize = 13.sp, fontWeight = if (cat == c) FontWeight.Bold else FontWeight.Normal,
                color = if (cat == c) Color.White else Muted,
                modifier = Modifier.clickable { cat = c }.padding(vertical = 4.dp))
        }
    }
    val shown = filterDefs.withIndex().filter { cat == "All" || it.value.cat == cat }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(shown) { _, iv ->
            val i = iv.index
            val f = iv.value
            val thumb = remember(frame, i) { frame?.let { fr -> if (f.look != null || i == 0) runCatching { renderFilterThumb(fr, f.look).asImageBitmap() }.getOrNull() else null } }
            Column(Modifier.clickable { actions.setFilter(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(62.dp).clip(RoundedCornerShape(14.dp)).background(f.swatch)
                        .then(if (state.filterIndex == i) Modifier.border(2.5.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier)
                ) {
                    if (thumb != null) androidx.compose.foundation.Image(
                        bitmap = thumb, contentDescription = f.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                }
                Text(f.name, fontSize = 11.sp, color = if (state.filterIndex == i) Color.White else Muted, modifier = Modifier.padding(top = 4.dp).width(62.dp), maxLines = 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Light", color = Muted, fontSize = 12.sp)
        Slider(
            value = state.filterIntensity, onValueChange = actions::setFilterIntensity,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
        )
        Text("Strong", color = Muted, fontSize = 12.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (state.lutPath == null) "Import LUT (.cube)" else "LUT on - replace", color = Accent, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { actions.importLut() }.padding(6.dp))
        if (state.lutPath != null) Text("Remove LUT", color = Muted, modifier = Modifier.clickable { actions.removeLut() }.padding(6.dp))
    }
}
