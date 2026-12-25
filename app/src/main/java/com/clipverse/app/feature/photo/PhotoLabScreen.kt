package com.clipverse.app.feature.photo

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.glam.BeautyDials
import com.clipverse.app.feature.glam.FilterGroups
import com.clipverse.app.feature.glam.FilterName
import com.clipverse.app.feature.glam.FilterStrip
import com.clipverse.app.feature.glam.FilterThumbs
import com.clipverse.app.feature.glam.GlamPanel
import com.clipverse.app.feature.glam.GlamSheet
import com.clipverse.app.feature.glam.VoiceStyle
import com.clipverse.app.feature.photofx.PhotoFxDoor
import com.clipverse.app.feature.photofx.PhotoFxKind
import com.clipverse.app.feature.photofx.rememberFxCover
import com.clipverse.app.feature.wish.BigButton
import com.clipverse.app.feature.wish.Head
import com.clipverse.app.feature.wish.Small
import com.clipverse.app.feature.wish.shareUri
import kotlinx.coroutines.launch

private enum class Tab(val label: String) { FILTERS("Filters"), BEAUTY("Beauty"), GLAM("Glam") }

/** Photo filters: the camera's filters, beauty and make-up on any photo. [onCamera] = take a new one, [onVideo] = the photo becomes a video with an effect. */
@Composable
fun PhotoLabScreen(onBack: () -> Unit, onCamera: (String) -> Unit, onVideo: () -> Unit, vm: PhotoLabViewModel = viewModel()) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { vm.open(it) }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (vm.fromDoor()) asked = true else if (!asked && vm.photo == null) { asked = true; pick() } }
    BackHandler(onBack = onBack)
    val thumbs = remember { FilterThumbs() }; val photo = vm.photo
    LaunchedEffect(photo) { thumbs.update(ctx, photo, if (photo != null && photo.height > photo.width) .36f else .5f) }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A0B24), CvColors.Background, CvColors.Background))).statusBarsPadding().navigationBarsPadding()) {
        Head("Photo filters", onBack) {
            if (photo != null) {
                Round(Icons.Filled.PhotoCamera, "Take a new photo") { onCamera(vm.settings.filterId) }
                Round(Icons.Filled.AddPhotoAlternate, "Choose another photo") { pick() }
            }
        }
        if (photo == null) { Empty(vm, { pick() }) { onCamera("porcelain") }; return@Column }

        var before by remember { mutableStateOf(false) }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            val b = if (before) photo else vm.shown ?: photo
            Image(b.asImageBitmap(), "Your photo", Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).pointerInput(Unit) { detectTapGestures(onPress = { before = true; tryAwaitRelease(); before = false }) }, contentScale = ContentScale.Fit)
            if (before) Tag("Before", Modifier.align(Alignment.TopCenter))
            else if (vm.faces == 0 && vm.shown != null) Tag("No face found: only the colours change", Modifier.align(Alignment.TopCenter))
            if (vm.shown == null || vm.faces < 0) CircularProgressIndicator(Modifier.size(42.dp), color = Color.White, strokeWidth = 3.dp)
            FilterName(vm.settings.filterId, Modifier.align(Alignment.Center))
        }
        vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
        var tab by rememberSaveable { mutableStateOf(Tab.FILTERS) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t -> val on = t == tab
                Text(t.label, color = if (on) Color.White else Color(0xAAFFFFFF), fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x33FFFFFF) else Color.Transparent).clickable { tab = t }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 7.dp)) }
            Text("Hold the photo to compare", color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f).padding(end = 6.dp))
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 134.dp)) {
            when (tab) {
                Tab.FILTERS -> Column { FilterGroups(vm.settings.filterId, { vm.choose(it) }); FilterStrip(vm.settings.filterId, { vm.choose(it) }, thumbs, Modifier.padding(top = 8.dp)) }
                Tab.BEAUTY -> BeautyDials(vm.settings) { vm.change(it) }
                Tab.GLAM -> GlamPanel(GlamSheet.GLAM, vm.settings, { vm.change(it) }, VoiceStyle.ORIGINAL, {}, { tab = Tab.FILTERS })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Small(if (vm.saving) "Saving" else if (vm.saved) "Saved" else "Save", if (vm.saved) Icons.Filled.Check else Icons.Filled.Download, Modifier.weight(1f)) {
                if (!vm.saved && !vm.saving) scope.launch { val ok = vm.save(); Toast.makeText(ctx, if (!ok) "Could not save the photo" else if (android.os.Build.VERSION.SDK_INT >= 29) "Saved in your gallery (Pictures/ClipVerse)" else "Saved in the phone's ClipVerse folder. To keep it in the gallery, use Share.", Toast.LENGTH_LONG).show() }
            }
            Small("Share", Icons.Filled.Share, Modifier.weight(1f)) { scope.launch { vm.file()?.let { sendPhoto(ctx, it) } } }
            Box(Modifier.weight(1.35f).clip(RoundedCornerShape(23.dp)).background(CvColors.Gradient)) {
                Row(Modifier.fillMaxWidth().height(46.dp).clickable { scope.launch { vm.forVideo()?.let { PhotoFxDoor.photos += it; onVideo() } } }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Filled.MovieFilter, null, tint = Color.White, modifier = Modifier.size(19.dp)); Text("Make a video", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun Empty(vm: PhotoLabViewModel, onPick: () -> Unit, onCamera: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (vm.opening) { CircularProgressIndicator(color = Color.White); return@Column }
        rememberFxCover(PhotoFxKind.GARDEN)?.let { Image(it.asImageBitmap(), null, Modifier.size(190.dp).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop) }
        Text("Beauty and colour filters for your photos", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
        Text("Smooth skin, soft light, flowers and glasses. Your photo stays on your phone.", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp))
        vm.problem?.let { Text(it, color = CvColors.Error, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp)) }
        BigButton("Choose a photo", Icons.Filled.AddPhotoAlternate, CvColors.Gradient, onClick = onPick)
        BigButton("Take a photo", Icons.Filled.PhotoCamera, androidx.compose.ui.graphics.SolidColor(Color(0xFF2A1F40)), Modifier.padding(top = 10.dp), onClick = onCamera)
    }
}

@Composable
private fun Tag(text: String, modifier: Modifier) = Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xB3000000)).padding(horizontal = 12.dp, vertical = 6.dp))

@Composable
private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(25.dp)) }

private fun sendPhoto(ctx: Context, f: java.io.File) {
    val uri = shareUri(ctx, f)
    val i = Intent(Intent.ACTION_SEND).apply { type = "image/jpeg"; putExtra(Intent.EXTRA_STREAM, uri); clipData = ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    try { ctx.startActivity(Intent.createChooser(i, "Share the photo")) } catch (e: ActivityNotFoundException) { Toast.makeText(ctx, "No app found to share the photo", Toast.LENGTH_SHORT).show() }
}
