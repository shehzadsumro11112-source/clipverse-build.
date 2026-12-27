@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.upload

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton
import com.clipverse.app.feature.sounds.SoundHub
import com.clipverse.app.feature.sounds.label
import com.clipverse.app.feature.editor.EditProject
import com.clipverse.app.feature.proeditor.ProEditorScreen
import com.clipverse.app.core.pro.rememberIsPro
import com.clipverse.app.feature.editor.EditorUi
import com.clipverse.app.feature.editor.EditorViewModel
import com.clipverse.app.feature.editor.LONG_MAX_MS
import com.clipverse.app.feature.editor.Stage
import com.clipverse.app.feature.editor.sourceAt
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import java.io.File
import java.util.Locale

/** Opens the phone's camera app and saves the recorded video to [input]. */
private class CaptureVideoContract : ActivityResultContract<Uri, Boolean>() {
    override fun createIntent(context: Context, input: Uri): Intent =
        Intent(MediaStore.ACTION_VIDEO_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, input)
            .putExtra(MediaStore.EXTRA_DURATION_LIMIT, (LONG_MAX_MS / 1000).toInt())
            .putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK
}

/**
 * Slice 1H: Upload = Pick (or continue the draft) -> Editor -> Details (title, description, cover) -> Upload progress.
 * Nobody needs an account to make a video; who posts one without an account is asked at the "Post" button.
 */
@Composable
fun UploadScreen(
    editorMode: Boolean = false,          // true = Edit tab (the Pro editor); false = "+" quick upload (video -> post screen)
    onOpenEditor: () -> Unit = {},
    onOpenShorts: () -> Unit,
    onOpenHome: () -> Unit = {},
    onStyle: () -> Unit = {},
    vm: EditorViewModel = viewModel()
) {
    val state by UploadManager.state.collectAsState()
    vm.quick = !editorMode

    // a video shared into ClipVerse (VEXORA "Post to ClipVerse", or another app) goes to the post screen
    val shared by com.clipverse.app.vexora.SharedVideo.uri.collectAsState()
    LaunchedEffect(shared, editorMode) {
        val u = shared ?: return@LaunchedEffect
        if (editorMode || vm.busy) return@LaunchedEffect
        com.clipverse.app.vexora.SharedVideo.uri.value = null
        com.clipverse.app.core.pro.PendingExtras.uris = emptyList()
        vm.pick(u)
    }

    val studioPost = com.clipverse.app.studio.StudioBridge.post
    LaunchedEffect(studioPost, editorMode) {
        if (editorMode && studioPost != null) {
            com.clipverse.app.studio.StudioBridge.post = null
            vm.useExported(File(studioPost))
        }
    }

    // Edit home > Projects: open that saved project in the editor (CapCut style: a "Loading..." screen, then the editor exactly as it was left).
    // The id is cleared only AFTER the project is open: clearing it first re-keyed this effect and cancelled the opening.
    val ctxU = androidx.compose.ui.platform.LocalContext.current
    val wantProject = if (editorMode) com.clipverse.app.feature.proeditor.OpenProject.id else null
    LaunchedEffect(wantProject) {
        val id = wantProject ?: return@LaunchedEffect
        com.clipverse.app.core.util.CrashReport.crumb("open project $id")
        val m = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.clipverse.app.feature.proeditor.ProjectStore.meta(ctxU, id) }
        val src = m?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.clipverse.app.feature.proeditor.ProjectStore.openableSource(ctxU, it) } }
        if (m == null || src == null) {
            android.widget.Toast.makeText(ctxU, "This project could not be opened (its videos are gone from the phone)", android.widget.Toast.LENGTH_LONG).show()
        } else vm.openSaved(m.id, src, m.durationMs, m.width, m.height)
        com.clipverse.app.feature.proeditor.OpenProject.id = null
    }
    if (wantProject != null) {
        // while the project is being opened: no "Create" page flash
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF111111)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = CvColors.Pink)
                Spacer(Modifier.height(12.dp))
                Text("Loading...", color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp)
            }
        }
        return
    }

    // the full-screen Editor hides the bottom bar
    val full = state is UploadState.Idle && vm.stage == Stage.EDIT && vm.project != null
    LaunchedEffect(full) { EditorUi.fullScreen = full }
    DisposableEffect(Unit) { onDispose { EditorUi.fullScreen = false } }

    if (full) {
        val p = vm.project
        if (p != null) {
            val pro = rememberIsPro()
            ProEditorScreen(
                sourceFile = File(p.videoPath),
                startMusic = p.musicPath?.let { File(it) },
                startMusicName = p.musicName,
                muteOriginal = p.videoVolume == 0f,
                isPro = pro,
                onBack = { if (vm.editFromDetails) vm.goDetails() else vm.discardDraft() },
                onPost = { f, cover -> vm.useExported(f, cover) },
                projectId = vm.editingProjectId
            )
            return
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CvColors.Background)
            .statusBarsPadding()
    ) {
        when {
            state !is UploadState.Idle -> ProgressView(
                state = state,
                isLong = vm.project?.type == "long",
                onOpenFeed = {
                    val long = vm.project?.type == "long"
                    UploadManager.reset()
                    vm.finished()
                    if (long) onOpenHome() else onOpenShorts()
                },
                onAnother = {
                    UploadManager.reset()
                    vm.finished()
                }
            )

            vm.stage == Stage.DETAILS && vm.project != null -> DetailsView(vm, editorMode)
            else -> PickView(vm, editorMode, onOpenEditor, onStyle)
        }
    }
}

// ---------------------------------------------------------------- 1) choose a video

@Composable
private fun PickView(vm: EditorViewModel, editorMode: Boolean, onOpenEditor: () -> Unit, onStyle: () -> Unit = {}) {
    val ctx = LocalContext.current
    var camUri by remember { mutableStateOf<Uri?>(null) }

    val onPickedList: (List<Uri>) -> Unit = { list ->
        val u = list.firstOrNull()
        if (u != null) {
            if (SoundHub.duet != null) vm.startDuet(u)
            else {
                // everything picked after the first goes into the Pro Editor behind it (videos and photos)
                com.clipverse.app.core.pro.PendingExtras.uris = list.drop(1)
                vm.pick(u)
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { list -> onPickedList(list) }
    // Version 34: ClipVerse's own picker (separate Videos / Photos tabs); the phone's picker is only the fallback when access is refused
    var showPicker by remember { mutableStateOf(false) }
    if (showPicker) com.clipverse.app.feature.proeditor.MediaPickerSheet(
        onPicked = { showPicker = false; onPickedList(it) },
        onDismiss = { showPicker = false },
        onSystemPicker = { showPicker = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    )
    // a video made in AI Lab goes straight into the editor
    LaunchedEffect(Unit) {
        com.clipverse.app.core.pro.PendingVideo.uri?.let { com.clipverse.app.core.pro.PendingVideo.uri = null; vm.pick(it) }
    }
    var showCamera by remember { mutableStateOf(false) }
    var cameraFilter by remember { mutableStateOf<String?>(null) }
    var cameraPhoto by remember { mutableStateOf(false) }
    var cameraWith by remember { mutableStateOf<com.clipverse.app.feature.glam.GlamSheet?>(null) }     // Glam Camera or Hide My Face opened directly
    LaunchedEffect(com.clipverse.app.feature.glam.GlamDoor.filter) {
        val f = com.clipverse.app.feature.glam.GlamDoor.filter
        if (f != null && !editorMode) { com.clipverse.app.feature.glam.GlamDoor.filter = null; cameraWith = null; cameraFilter = f; cameraPhoto = com.clipverse.app.feature.glam.GlamDoor.photo; com.clipverse.app.feature.glam.GlamDoor.photo = false; showCamera = true }
    }
    // the same, from a card on Home or in Edit
    LaunchedEffect(com.clipverse.app.feature.glam.GlamDoor.open) {
        val s = com.clipverse.app.feature.glam.GlamDoor.open
        if (s != null && !editorMode) { com.clipverse.app.feature.glam.GlamDoor.open = null; cameraWith = s; cameraFilter = null; showCamera = true }
    }
    val camera = rememberLauncherForActivityResult(CaptureVideoContract()) { ok ->
        val u = camUri
        if (ok && u != null) { if (SoundHub.duet != null) vm.startDuet(u) else vm.pick(u) }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (editorMode) CvLogoHeader("ClipVerse Editor", "Trim, music, text, effects and animations. Choose videos or photos to start a new project.")
        else CvLogoHeader("Upload to ClipVerse", "Pick a video and post it in seconds.")
        Spacer(Modifier.height(30.dp))

        if (editorMode) {
            com.clipverse.app.studio.StudioCard()
            Spacer(Modifier.height(14.dp))
        }

        SoundHub.pending?.let { s ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CvColors.Surface)
                    .border(1.dp, CvColors.Pink, RoundedCornerShape(18.dp))
                    .padding(20.dp)
            ) {
                Text("♪ " + s.label, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Record or choose your video below. This sound will be added to it.", color = CvColors.TextSecondary, fontSize = 13.sp)
                TextButton(onClick = { SoundHub.pending = null }) { Text("Remove sound", color = CvColors.Pink) }
            }
            Spacer(Modifier.height(14.dp))
        }
        SoundHub.duet?.let { d ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CvColors.Surface)
                    .border(1.dp, CvColors.Pink, RoundedCornerShape(18.dp))
                    .padding(20.dp)
            ) {
                Text("🎭 Duet with @" + d.name, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Record or choose your video below. It will be placed next to the original, with both sounds.", color = CvColors.TextSecondary, fontSize = 13.sp)
                TextButton(onClick = { SoundHub.duet = null }) { Text("Cancel Duet", color = CvColors.Pink) }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (vm.hasDraft) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CvColors.Surface)
                    .border(1.dp, CvColors.Pink, RoundedCornerShape(18.dp))
                    .padding(20.dp)
            ) {
                Text("You have an unfinished draft", color = CvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("Continue editing where you stopped.", color = CvColors.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GradientButton(text = "Continue editing", onClick = { vm.continueDraft() })
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { vm.discardDraft() }) { Text("Discard", color = CvColors.Pink) }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        PremiumChoice(
            icon = if (editorMode) androidx.compose.material.icons.Icons.Filled.VideoLibrary else androidx.compose.material.icons.Icons.Filled.CloudUpload,
            title = if (editorMode) "New project" else "Upload a video",
            sub = if (editorMode) "Choose videos and photos to edit" else "Choose from your gallery",
            accent = 0,
            onClick = { showPicker = true }
        )
        Spacer(Modifier.height(14.dp))
        PremiumChoice(
            icon = androidx.compose.material.icons.Icons.Filled.Videocam,
            title = "Record a video",
            sub = "ClipVerse camera: timer, flash, record in parts",
            accent = 1,
            onClick = { cameraWith = null; cameraFilter = null; showCamera = true }
        )
        Spacer(Modifier.height(14.dp))
        com.clipverse.app.feature.play.PlayCards(); Spacer(Modifier.height(12.dp))
        com.clipverse.app.feature.glam.GlamCards { cameraWith = it; cameraFilter = null; showCamera = true }
        if (!editorMode) { Spacer(Modifier.height(12.dp)); com.clipverse.app.feature.home.PhotoCards() }
        if (!editorMode) { Spacer(Modifier.height(14.dp)); com.clipverse.app.feature.style.StyleBanner(onStyle) }
        val systemCamera: () -> Unit = {
                try {
                    val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
                    val f = File(dir, "rec_${System.currentTimeMillis()}.mp4")
                    val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                    camUri = u
                    camera.launch(u)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "The camera could not be opened.", Toast.LENGTH_SHORT).show()
                }
            }
        if (showCamera) androidx.compose.ui.window.Dialog(
            onDismissRequest = { showCamera = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            com.clipverse.app.core.ui.WholeScreen()
            CameraScreen(
                onDone = { u -> showCamera = false; if (SoundHub.duet != null) vm.startDuet(u) else vm.pick(u) },
                onClose = { showCamera = false },
                onFallback = { showCamera = false; systemCamera() },
                open = cameraWith, filter = cameraFilter, photoFirst = cameraPhoto && cameraFilter != null,
                // a photo goes to Photo filters: there it can be changed, saved, shared or become a video
                onPhoto = if (editorMode || SoundHub.duet != null || SoundHub.pending != null) null else { b, s ->
                    com.clipverse.app.feature.photo.PhotoDoor.photo = b; com.clipverse.app.feature.photo.PhotoDoor.settings = s
                    showCamera = false; com.clipverse.app.feature.home.CreateDoor.route = com.clipverse.app.core.navigation.Routes.PHOTO
                }
            )
        }
        if (!editorMode) {
            Spacer(Modifier.height(14.dp))
            PremiumChoice(
                icon = androidx.compose.material.icons.Icons.Filled.ContentCut,
                title = "Open the Pro Editor",
                sub = "Edit first: music, text, effects, animations",
                accent = 2,
                onClick = onOpenEditor
            )
        }
        if (vm.busy) {
            Spacer(Modifier.height(16.dp))
            Text(
                if (vm.duetProgress >= 0) "Making your Duet... ${vm.duetProgress}%" else "Opening your video...",
                color = CvColors.TextSecondary
            )
        }
        vm.loadError?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = CvColors.Error, textAlign = TextAlign.Center)
        }
        if (vm.hasDraft) {
            Spacer(Modifier.height(10.dp))
            Text("Choosing a new video replaces the draft.", color = CvColors.TextSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BigChoice(title: String, sub: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CvColors.Surface)
            .border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(20.dp)
    ) {
        Text(title, color = CvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(sub, color = CvColors.TextSecondary, fontSize = 13.sp)
    }
}

private val hashtagIdeas = listOf("#funny", "#comedy", "#gaming", "#vlog", "#trending", "#viral", "#music")

// ---------------------------------------------------------------- 2) title, description, cover

@Composable
private fun DetailsView(vm: EditorViewModel, editorMode: Boolean) {
    val ctx = LocalContext.current
    val p = vm.project ?: return
    // quick upload: back = leave (asks first); after editing (or in the Edit tab) back = to the editor
    var askLeave by remember { mutableStateOf(false) }
    val goBack = { if (editorMode) vm.backToEdit() else askLeave = true }
    BackHandler { goBack() }
    if (askLeave) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Discard this video?") },
        text = { Text("It will not be posted. You can choose another video.") },
        confirmButton = { TextButton(onClick = { askLeave = false; vm.discardDraft() }) { Text("Discard", color = CvColors.Pink) } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Text("Keep") } }
    )
    val problem = vm.problem().takeUnless { vm.soundBusy || vm.soundError != null }     // the line of the sound says it itself
    var preview by remember { mutableStateOf(false) }
    if (preview) PostPreview(p) { preview = false }

    val frame by produceState<ImageBitmap?>(null, p.videoPath, p.coverMs) {
        kotlinx.coroutines.delay(150)
        value = VideoPrep.frameAt(ctx, Uri.fromFile(File(p.videoPath)), p.coverMs)?.asImageBitmap()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = CvColors.TextPrimary,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable { goBack() }.padding(8.dp)
            )
            Spacer(Modifier.width(6.dp))
            CvLogo(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("New post", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            // the editor only when wanted
            PillButton(androidx.compose.material.icons.Icons.Filled.ContentCut, if (editorMode) "Editor" else "Edit") {
                if (editorMode) vm.backToEdit() else vm.editFromPost()
            }
        }

        // ---- cover ----
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 128.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CvColors.Surface)
                    .clickable(enabled = !vm.soundBusy) { preview = true }
            ) {
                frame?.let {
                    Image(bitmap = it, contentDescription = "Thumbnail", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Color(0x99000000)).padding(vertical = 5.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(17.dp))
                    Text("Preview", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Thumbnail", color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Slide to choose the picture (${fmt(p.outPosition(p.coverMs))})", color = CvColors.TextSecondary, fontSize = 12.sp)
                Slider(
                    value = p.outPosition(p.coverMs).toFloat(),
                    onValueChange = { vm.setCover(sourceAt(p, it.toLong())) },
                    valueRange = 0f..p.outDurationMs.toFloat().coerceAtLeast(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = CvColors.Pink,
                        activeTrackColor = CvColors.Pink,
                        inactiveTrackColor = CvColors.Outline
                    )
                )
            }
        }

        // ---- the sound ----
        Spacer(Modifier.height(14.dp))
        PostSound(vm, p)

        // ---- Short / Long ----
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TypeChip("Short (up to 2 min)", p.type == "short") { vm.setMeta(type = "short") }
            TypeChip("Long (up to 5 min)", p.type == "long") { vm.setMeta(type = "long") }
        }
        Spacer(Modifier.height(6.dp))
        Text("Final video length: ${fmt(p.outDurationMs)}", color = CvColors.TextSecondary, fontSize = 12.sp)
        problem?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = CvColors.Error, fontSize = 13.sp)
        }

        // ---- texts ----
        // "Make a video with #tag" on a hashtag page
        LaunchedEffect(Unit) { com.clipverse.app.feature.search.NextPost.tag?.let { t -> com.clipverse.app.feature.search.NextPost.tag = null; if (t !in com.clipverse.app.core.find.Tags.of(p.caption)) vm.setMeta(caption = (p.caption.trimEnd() + " #" + t).trim()) } }
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = p.title,
            onValueChange = { vm.setMeta(title = it.take(90)) },
            label = { Text("Title (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = p.caption,
            onValueChange = { vm.setMeta(caption = it.take(500)) },
            label = { Text("Description and #hashtags") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors()
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            hashtagIdeas.forEach { tag ->
                Text(
                    text = tag,
                    color = CvColors.TextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CvColors.SurfaceHigh)
                        .clickable {
                            if (!p.caption.contains(tag)) vm.setMeta(caption = (p.caption.trimEnd() + " " + tag).trim())
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // ---- who can watch, who can comment (starts with the choices of Safe Mode) ----
        Spacer(Modifier.height(18.dp))
        val safe by com.clipverse.app.core.safe.SafeMode.prefs.collectAsState()
        var watch by remember(safe.watch) { mutableStateOf(safe.watch) }
        var cm by remember(safe.comments) { mutableStateOf(safe.comments) }
        var duet by remember(safe.duet) { mutableStateOf(safe.duet) }
        var save by remember(safe.save) { mutableStateOf(safe.save) }
        com.clipverse.app.feature.safe.PostPrivacy(watch, { watch = it }, cm, { cm = it }, duet, { duet = it }, save, { save = it })

        // ---- upload ----
        Spacer(Modifier.height(24.dp))
        GradientButton(
            text = "Post to ClipVerse",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val req = vm.request()
                if (req == null) {
                    Toast.makeText(ctx, vm.problem() ?: "Choose a video first.", Toast.LENGTH_SHORT).show()
                } else {
                    val go = { UploadManager.start(ctx, req.copy(audience = watch, comments = cm, noDuet = !duet, noSave = !save)) }
                    if (ServiceLocator.auth.user.value != null) go() else JoinDoor.open(JoinWhy.POST, picture = frame?.asAndroidBitmap(), then = go)
                }
            }
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = CvColors.TextPrimary,
    unfocusedTextColor = CvColors.TextPrimary,
    focusedBorderColor = CvColors.Pink,
    unfocusedBorderColor = CvColors.Outline,
    cursorColor = CvColors.Pink,
    focusedLabelColor = CvColors.Pink,
    unfocusedLabelColor = CvColors.TextSecondary
)

@Composable
private fun TypeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = CvColors.TextPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) CvColors.Pink else CvColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    )
}

// ---------------------------------------------------------------- 3) progress / result

@Composable
private fun ProgressView(state: UploadState, isLong: Boolean, onOpenFeed: () -> Unit, onAnother: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when (state) {
            is UploadState.Working -> {
                val processing = state.stage.startsWith("Processing") || state.stage == "Saving"
                Text(
                    text = if (processing) "${state.stage}..." else if (state.stage == "Uploading") "Uploading your video" else "${state.stage}...",
                    color = CvColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(18.dp))
                if (processing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = CvColors.Pink,
                        trackColor = CvColors.Outline
                    )
                } else {
                    Text("${state.percent}%", color = CvColors.TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = CvColors.Pink,
                        trackColor = CvColors.Outline
                    )
                }
                if (state.note.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(state.note, color = CvColors.TextSecondary, fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Keep the app open until the upload is finished.",
                    color = CvColors.TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                if (!processing) {
                    Spacer(Modifier.height(18.dp))
                    TextButton(onClick = { UploadManager.cancel() }) { Text("Cancel", color = CvColors.Pink) }
                }
            }

            is UploadState.Done -> {
                Text("Uploaded!", color = CvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (com.clipverse.app.data.model.VideoPlace.audience(state.videoId) == com.clipverse.app.data.model.Audience.FOLLOWERS) "Your followers can watch it now: in \"Following\" and on your profile."
                    else if (com.clipverse.app.data.model.VideoPlace.audience(state.videoId) == com.clipverse.app.data.model.Audience.ONLY_ME) "Only you can watch it. You find it on your profile."
                    else if (state.ready) "Your video is live in the app and on the website."
                    else "Your video is still being processed. It will appear in the app and on the website in a few minutes.",
                    color = CvColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))
                GradientButton(text = if (isLong) "Open Home" else "Open Shorts", onClick = onOpenFeed)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onAnother) { Text("Upload another video", color = CvColors.Pink) }
            }

            is UploadState.Failed -> {
                Text("Upload failed", color = CvColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(state.message, color = CvColors.Error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                GradientButton(text = "Try again", onClick = { UploadManager.reset() })
            }

            UploadState.Idle -> Unit
        }
    }
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}
