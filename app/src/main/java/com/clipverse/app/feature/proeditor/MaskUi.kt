package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * CapCut-style Mask panel for the selected video clip: shapes in a row (None, Split, Filmstrip, Circle, Rectangle, Heart, Star),
 * Invert, then Position / Size / Rotation / Feather sliders. Every change shows at once in the preview (ClipMaskEffect).
 */

private val MCyan = Color(0xFF00C8E0)
private val MBg = Color(0xFF242424)
private val MMuted = Color(0xFF9A9AA6)

private val maskIcons: List<ImageVector> = listOf(
    Icons.Filled.Block, Icons.Filled.VerticalSplit, Icons.Filled.ViewDay, Icons.Filled.RadioButtonUnchecked,
    Icons.Filled.CropSquare, Icons.Filled.FavoriteBorder, Icons.Filled.StarBorder
)

/** [onChange] (key, change): key merges one slider drag into one undo step (null = a tap). */
@Composable
fun MaskSheet(clip: Clip, onChange: (String?, (Clip) -> Clip) -> Unit, onDismiss: () -> Unit) {
    val conf = LocalConfiguration.current
    if (conf.screenWidthDp > conf.screenHeightDp) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopEnd, onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.PopupProperties(focusable = true, dismissOnClickOutside = false)
        ) {
            Box(Modifier.width((conf.screenWidthDp * 0.40f).dp).height(conf.screenHeightDp.dp).background(MBg)) {
                androidx.activity.compose.BackHandler(onBack = onDismiss)
                MaskPanel(clip, onChange, onDismiss, Modifier.fillMaxSize().padding(top = 8.dp))
            }
        }
    } else MaskBottomSheet(clip, onChange, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaskBottomSheet(clip: Clip, onChange: (String?, (Clip) -> Clip) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) {
        MaskPanel(clip, onChange, onDismiss, Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.5f).dp).navigationBarsPadding())
    }
}

@Composable
private fun MaskPanel(clip: Clip, onChange: (String?, (Clip) -> Clip) -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    val kind = clip.maskKind.coerceIn(0, maskNames.lastIndex)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Mask", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (kind != 0) Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(if (clip.maskInvert) MCyan else Color(0xFF3A3A3A))
                    .clickable { onChange(null) { it.copy(maskInvert = !it.maskInvert) } }.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.InvertColors, null, tint = if (clip.maskInvert) Color.Black else Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Invert", color = if (clip.maskInvert) Color.Black else Color.White, fontSize = 13.sp)
            }
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(26.dp).clickable(onClick = onDismiss))
        }
        // ---- shapes
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            maskNames.forEachIndexed { i, name ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                    onChange(null) { c ->
                        if (i == 0) c.copy(maskKind = 0)
                        // first time: start in the middle with a good size (old saves read 0s)
                        else if (c.maskKind == 0 && c.maskSize <= 0f) c.copy(maskKind = i, maskX = 0.5f, maskY = 0.5f, maskSize = 0.6f, maskFeather = 0.1f)
                        else c.copy(maskKind = i)
                    }
                }) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF333333))
                            .then(if (kind == i) Modifier.border(2.dp, MCyan, RoundedCornerShape(12.dp)) else Modifier),
                        contentAlignment = Alignment.Center
                    ) { Icon(maskIcons[i], name, tint = Color.White, modifier = Modifier.size(26.dp)) }
                    Text(name, color = if (kind == i) Color.White else MMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        if (kind == 0) {
            Text("Pick a shape: the clip shows only inside it.", color = MMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            return@Column
        }
        // ---- sliders
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            MaskSlider("Left / right", clip.maskX, 0f..1f) { v -> onChange("x") { it.copy(maskX = v) } }
            MaskSlider("Up / down", clip.maskY, 0f..1f) { v -> onChange("y") { it.copy(maskY = v) } }
            if (kind != 1) MaskSlider("Size", clip.maskSize.takeIf { it > 0f } ?: 0.6f, 0.05f..1.6f) { v -> onChange("s") { it.copy(maskSize = v) } }
            MaskSlider("Rotation", clip.maskRot, -180f..180f, "%.0f°") { v -> onChange("r") { it.copy(maskRot = v) } }
            MaskSlider("Feather", clip.maskFeather, 0f..1f) { v -> onChange("f") { it.copy(maskFeather = v) } }
            Text(
                "Reset", color = MCyan, fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 8.dp).clip(CircleShape)
                    .clickable { onChange(null) { it.copy(maskX = 0.5f, maskY = 0.5f, maskSize = 0.6f, maskRot = 0f, maskFeather = 0.1f, maskInvert = false) } }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun MaskSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: String = "%.0f%%", onValue: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MMuted, fontSize = 12.sp, modifier = Modifier.width(84.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive), onValueChange = onValue, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = MCyan, inactiveTrackColor = Color(0xFF4A4A4A)),
            modifier = Modifier.weight(1f)
        )
        Text(
            if (fmt.contains("%%")) fmt.format(value * 100f) else fmt.format(value),
            color = Color.White, fontSize = 12.sp, modifier = Modifier.width(44.dp).padding(start = 6.dp)
        )
    }
}

/** Retouch (beauty) for the selected clip: Smooth, Brighten, Rosy. Works on skin only (found by colour). */
@Composable
fun RetouchSheet(clip: Clip, onChange: (String?, (Clip) -> Clip) -> Unit, onDismiss: () -> Unit) {
    val conf = LocalConfiguration.current
    val body: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Retouch", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("Reset", color = MCyan, fontSize = 13.sp, modifier = Modifier.clip(CircleShape)
                    .clickable { onChange(null) { it.copy(beautySmooth = 0f, beautyBright = 0f, beautyRosy = 0f) } }.padding(8.dp))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(26.dp).clickable(onClick = onDismiss))
            }
            Text("Smooths and brightens skin. Eyes, hair and edges stay sharp.", color = MMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            Column(Modifier.padding(horizontal = 14.dp)) {
                MaskSlider("Smooth", clip.beautySmooth, 0f..1f) { v -> onChange("bs") { it.copy(beautySmooth = v) } }
                MaskSlider("Brighten", clip.beautyBright, 0f..1f) { v -> onChange("bb") { it.copy(beautyBright = v) } }
                MaskSlider("Rosy", clip.beautyRosy, 0f..1f) { v -> onChange("br") { it.copy(beautyRosy = v) } }
                Text(
                    "Auto", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(MCyan)
                        .clickable { onChange(null) { it.copy(beautySmooth = 0.55f, beautyBright = 0.35f, beautyRosy = 0.2f) } }
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                )
            }
        }
    }
    if (conf.screenWidthDp > conf.screenHeightDp) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopEnd, onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.PopupProperties(focusable = true, dismissOnClickOutside = false)
        ) {
            Box(Modifier.width((conf.screenWidthDp * 0.40f).dp).height(conf.screenHeightDp.dp).background(MBg)) {
                androidx.activity.compose.BackHandler(onBack = onDismiss)
                body(Modifier.fillMaxSize().padding(top = 8.dp))
            }
        }
    } else RetouchBottomSheet(onDismiss) { body(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RetouchBottomSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MBg, contentColor = Color.White, scrimColor = Color.Transparent
    ) { content() }
}
