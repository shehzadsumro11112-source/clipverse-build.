package com.clipverse.app.feature.proeditor

import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import com.clipverse.app.feature.editor.EditorFiles
import com.clipverse.app.feature.editor.VoiceRecorder
import java.io.File
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlin.math.min
import kotlin.math.roundToInt

/** What the things picked in our own picker are for. */
private enum class PickFor { CLIP, BIN, LAYER, REPLACE }

/**
 * The ClipVerse Pro editor. Layout (top -> bottom): back + Export | preview | timeline | audio track | text track | 7-tab toolbar.
 *
 * @param sourceFile the video chosen on the Create screen
 * @param isPro Pro (free trial or paid)? Pro = no watermark, 1080p/4K and the Pro tools
 * @param onPost called with the exported file when the person chooses "Post to My World"
 */
@OptIn(UnstableApi::class)
@Composable
fun ProEditorScreen(
    sourceFile: File,
    startMusic: File?,
    startMusicName: String,
    muteOriginal: Boolean,
    isPro: Boolean,
    onBack: () -> Unit,
    onPost: (File, Long) -> Unit,   // exported file + chosen cover time in ms (-1 = no cover chosen)
    vm: EditorViewModel = viewModel(),
    projectId: String? = null       // a saved project opened from Edit home > Projects (null = a new edit = a new project)
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsState()
    val library by vm.library.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val proNow by rememberUpdatedState(isPro)

    val controller = remember { PreviewController(context) }
    // one stable function: UI parts call it themselves while drawing, so EditorScreen does not recompose per frame
    val positionProvider = remember(controller) { { controller.positionMs } }
    DisposableEffect(Unit) { onDispose { controller.release() } }
    val recorder = remember { VoiceRecorder(context) }
    DisposableEffect(Unit) { onDispose { recorder.stopQuiet() } }

    var tab by remember { mutableStateOf<ToolTab?>(null) }
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    var ttsBusy by remember { mutableStateOf(false) }   // Text to Speech screen: "Generating voice..."
    var musicSheet by remember { mutableStateOf(false) }
    var safeMusic by remember { mutableStateOf(false) }
    var safeMood by remember { mutableStateOf("happy") }
    var bgDialog by remember { mutableStateOf(false) }
    var cropSheet by remember { mutableStateOf(false) }
    var templatesSheet by remember { mutableStateOf(false) }
    var voiceDialog by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var showPaywall by remember { mutableStateOf(false) }
    var transformClipId by remember { mutableStateOf<Long?>(null) }      // Transform open on this main clip
    var xfLive by remember { mutableStateOf(ClipKf(0L)) }               // its live zoom / move
    var showMediaPicker by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf(PickFor.CLIP) }       // our own picker (Videos / Photos tabs): what happens with the picked things
    var exportedFile by remember { mutableStateOf<File?>(null) }
    var gifProgress by remember { mutableStateOf(-1) }               // >= 0 while "Save as GIF" runs
    var gifJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var exportReport by remember { mutableStateOf<ExportReport?>(null) }
    var lastExportQuality by remember { mutableStateOf<ExportQuality?>(null) }
    var exportJob by remember { mutableStateOf<Job?>(null) }

    var sub by remember { mutableStateOf<String?>(null) }               // upright: the opened part of the bar at the bottom
    var edgePicture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }          // upright: the picture at an edge that is being pulled
    var draftAsk by remember { mutableStateOf(false) }
    var draftReady by remember { mutableStateOf(false) }
    // the edit is saved a moment after every change (not while the "continue?" question is open)
    LaunchedEffect(state, draftReady) {
        if (draftReady && state.clips.isNotEmpty()) { delay(1500); vm.saveDraft(sourceFile.absolutePath) }
    }
    if (draftAsk) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            title = { Text("Continue your last edit?") },
            text = { Text("You have a saved edit of this video.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    draftAsk = false
                    scope.launch {
                        if (!vm.restoreDraft(sourceFile.absolutePath)) Toast.makeText(context, "The saved edit could not be opened (its files are gone)", Toast.LENGTH_LONG).show()
                        draftReady = true
                    }
                }) { Text("Continue") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { vm.clearDraft(); draftAsk = false; draftReady = true }) { Text("Start over") }
            }
        )
    }

    // leaving the editor: the project is saved at once (Edit home > Projects)
    val leave: () -> Unit = { if (draftReady) vm.saveDraftNow(sourceFile.absolutePath); onBack() }
    BackHandler { leave() }

    // ---- load the chosen video once (coming back from another screen keeps the edits), keep the player in sync
    LaunchedEffect(sourceFile.absolutePath, projectId) {
        val key = projectId ?: sourceFile.absolutePath
        if (vm.loadedFor != key) {
            vm.loadedFor = key
            vm.reset()
            vm.musicFor = null
            if (projectId != null) {
                // a saved project: exactly as it was left
                if (!vm.openProject(projectId)) {
                    Toast.makeText(context, "This project's videos are gone from the phone", Toast.LENGTH_LONG).show()
                    vm.projectId = null
                    vm.addVideos(listOf(Uri.fromFile(sourceFile)))
                }
                draftReady = true
                vm.refreshLibrary()
                return@LaunchedEffect
            }
            vm.projectId = ProjectStore.newId()        // a new edit = a new project (saved by itself while you work)
            val extras = com.clipverse.app.core.pro.PendingExtras.uris
            val firstPhoto = com.clipverse.app.core.pro.PendingExtras.firstIsPhoto
            com.clipverse.app.core.pro.PendingExtras.uris = emptyList()
            com.clipverse.app.core.pro.PendingExtras.firstIsPhoto = false
            if (extras.isEmpty() && !firstPhoto) vm.addVideos(listOf(Uri.fromFile(sourceFile)))
            else vm.addInitial(Uri.fromFile(sourceFile), firstPhoto, extras)
            draftReady = true
        } else draftReady = true
        vm.refreshLibrary()
    }
    // "Use this sound": the sound may finish downloading a moment after the editor opened
    LaunchedEffect(startMusic?.absolutePath) {
        if (startMusic != null && vm.musicFor != startMusic.absolutePath) {
            vm.musicFor = startMusic.absolutePath
            vm.setStartMusic(startMusic, startMusicName, muteOriginal)
        }
    }
    LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    LaunchedEffect(Unit) { com.clipverse.app.core.ads.ExportAd.preload(context) }      // Version 24: the export ad is loaded in advance
    LaunchedEffect(state.clips) { controller.setClips(state.clips); controller.setHeads(state.clips); controller.redrawPaused() }
    // a template picked on the Templates page
    LaunchedEffect(state.clips.isNotEmpty()) {
        val t = com.clipverse.app.core.pro.PendingTemplate.template
        if (t != null && state.clips.isNotEmpty()) {
            com.clipverse.app.core.pro.PendingTemplate.template = null
            vm.applyTemplate(t, 0L)
        }
    }
    // a tool tapped on the Edit home (Auto captions / AutoCut / Background Remove): run it once the video is loaded
    LaunchedEffect(state.clips.isNotEmpty(), draftReady) {
        val a = com.clipverse.app.core.pro.PendingAuto.action
        if (a != null && state.clips.isNotEmpty() && draftReady) {
            com.clipverse.app.core.pro.PendingAuto.action = null
            when (a) {
                "captions" -> { tab = ToolTab.CAPTIONS; vm.autoCaptions(CaptionLang.URDU) }
                "autocut" -> vm.autoCut()
                "bgremove" -> bgDialog = true
            }
        }
    }
    LaunchedEffect(state.audio) { controller.setAudio(state.audio) }
    LaunchedEffect(state.extraAudios) { controller.setExtraAudios(state.extraAudios) }
    LaunchedEffect(state.voice) { controller.setVoice(state.voice) }
    // Version 32.1: filters are LIVE. A colour look is one shared effect whose settings change in place (no rebuild of the video
    // effect chain, no new shader), so a tap or a slider move shows on the very next frame; a paused picture is redrawn at once.
    val filterPanelOpen = tab == ToolTab.FILTERS || tab == ToolTab.ADJUST
    // Version 33: every clip has its OWN filter. Changing a filter / strength only changes the data the shader reads (gradeRanges);
    // the video effect chain is rebuilt only for other changes, so the video keeps playing from the same frame.
    val gradeRanges = remember(state.clips, state.filterIndex, state.filterIntensity) { gradeRangesOf(state) }
    val liveFilter = gradeRanges.isNotEmpty() || filterPanelOpen
    LaunchedEffect(gradeRanges) { controller.setGradeRanges(gradeRanges) }
    // while the Filters panel is open, the clip under the playhead is the one that gets the filter
    val playClipId = run {
        var acc = 0L
        var found: Long? = null
        for (c in state.clips) { if (controller.positionMs < acc + c.timelineMs) { found = c.id; break }; acc += c.timelineMs }
        found ?: state.clips.lastOrNull()?.id
    }
    LaunchedEffect(tab, playClipId) { if (tab == ToolTab.FILTERS && playClipId != null) vm.selectClip(playClipId) }
    // transitions / clip effects / masks / animations: their data is updated live; the chain only changes when a STAGE is added
    val liveClips = remember { LiveClips() }
    var transitionOverlay by remember { mutableStateOf(true) }
    val outAspectNow = outputAspect(state)
    LaunchedEffect(outAspectNow) { controller.headFrames.outAspect = outAspectNow; controller.setHeads(state.clips) }
    val clipStructure = remember(state.clips) { liveClips.update(state.clips); liveClips.structure() }
    LaunchedEffect(
        liveFilter, state.mirror, state.rotation, state.crop, state.adjBrightness, state.adjContrast, state.adjSaturation,
        state.adjWarmth, state.adjTint, state.adjHue, state.lutPath, state.fitMode, clipStructure,
        state.adjSharpen, state.adjHighlights, state.adjShadows, state.adjFade, state.adjVignette, state.adjGrain,
        controller.blendVersion, controller.blendPreviewOn, transformClipId
    ) {
        controller.syncBlend(state.overlays, state.images)
        delay(120)          // a slider drag changes the look many times a second: build the new chain once it settles
        // Only transitions (no filter / effect / mask ...)? Then the player plays WITHOUT the effect pipeline and the transitions are
        // drawn on top of it (TransitionOverlayView). Media3's effect pipeline can freeze the picture at a cut between two clips.
        val xf = if (transformClipId != null) controller.liveClipXf else null
        val base = previewEffects(state, { controller.positionMs }, controller.blendSources(), null, if (liveFilter) controller.liveGrade else null, xf, liveClips)
        transitionOverlay = base.isEmpty()
        controller.setEffects(
            if (transitionOverlay) base
            else previewEffects(state, { controller.positionMs }, controller.blendSources(), controller.overlapFrames(), if (liveFilter) controller.liveGrade else null, xf, liveClips)
        )
    }
    // Transform: the live values go to the GL effect; a paused picture is drawn again
    LaunchedEffect(transformClipId, xfLive) {
        val l = controller.liveClipXf
        l.scale = xfLive.scale; l.x = xfLive.x; l.y = xfLive.y
        l.clipId = transformClipId ?: -1L
        controller.redrawPaused()
    }
    // Transform closes when another clip / nothing is selected or the clip is gone
    LaunchedEffect(state.selectedClipId, state.clips) {
        val id = transformClipId ?: return@LaunchedEffect
        if (state.selectedClipId != id || state.clips.none { it.id == id }) transformClipId = null
    }
    // moving / resizing a blended layer only updates its source (the effect list stays)
    LaunchedEffect(state.overlays, state.images) { controller.syncBlend(state.overlays, state.images) }
    LaunchedEffect(state.overlays) { controller.setOverlays(state.overlays) }
    LaunchedEffect(Unit) {
        while (true) {
            if (controller.isPlaying) { controller.refreshPosition(); withFrameNanos { } } else delay(100)   // follow the screen's frame rate
        }
    }

    // ---- pickers (Photo Picker API: no storage permission needed)
    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.setLut(u) } }
    val gifPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.addGif(u, controller.positionMs) } }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importAudio) }
    val extractPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::extractAudio) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { uri -> vm.addImage(uri, controller.positionMs) } }
    var replaceImageId by remember { mutableStateOf<Long?>(null) }
    var imageAdjustId by remember { mutableStateOf<Long?>(null) }
    val imageReplacePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = replaceImageId
        if (uri != null && id != null) vm.replaceImage(id, uri)
        replaceImageId = null
    }
    var musicReplace by remember { mutableStateOf(false) }
    var audioVolumeDialog by remember { mutableStateOf(false) }
    var audioFadeDialog by remember { mutableStateOf(false) }
    var coverSheet by remember { mutableStateOf(false) }
    var gifSearchOpen by remember { mutableStateOf(false) }
    var stockOpen by remember { mutableStateOf(false) }
    var clipKfId by remember { mutableStateOf<Long?>(null) }
    var blendTarget by remember { mutableStateOf<Pair<Boolean, Long>?>(null) }
    var clipFxId by remember { mutableStateOf<Long?>(null) }
    var animClipId by remember { mutableStateOf<Long?>(null) }      // clip whose Animations panel is open
    var maskClipId by remember { mutableStateOf<Long?>(null) }      // clip whose Mask panel is open
    var fxClipId by remember { mutableStateOf<Long?>(null) }        // clip whose Effects panel is open
    var retouchClipId by remember { mutableStateOf<Long?>(null) }   // clip whose Retouch panel is open
    var playReport by remember { mutableStateOf<String?>(null) }      // long press on Play: player report to copy
    var slowmoClipId by remember { mutableStateOf<Long?>(null) }    // clip for the "Smooth slow-mo" choice (2x / 4x)
    val aiTask by vm.aiTask.collectAsState()
    var animPreview by remember { mutableStateOf(0 to 0) }          // (slot, counter): play that part after a pick / slider move
    var beatDialog by remember { mutableStateOf(false) }
    var freezeDialog by remember { mutableStateOf(false) }
    var sfxDialog by remember { mutableStateOf(false) }
    var replaceOverlayId by remember { mutableStateOf<Long?>(null) }
    var transitionClipId by remember { mutableStateOf<Long?>(null) }     // Version 19: the cut (clip before it) whose picker is open
    var transitionApplyAll by remember { mutableStateOf(false) }
    var overlayPickerOpen by remember { mutableStateOf(false) }      // Version 18: "Add overlay" picker
    var overlayAdjustId by remember { mutableStateOf<Long?>(null) }
    // which overlay-video tool dialog is open: (overlay id, 1 speed / 2 mask / 3 green screen / 4 animation)
    var overlayTool by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    val overlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val rid = replaceOverlayId
        if (uri != null) { if (rid != null) vm.replaceOverlay(rid, uri) else vm.addOverlay(uri, controller.positionMs) }
        replaceOverlayId = null
    }
    var replaceClipId by remember { mutableStateOf<Long?>(null) }
    val portraitNow by rememberUpdatedState(androidx.compose.ui.platform.LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE)
    /** The picked videos / photos go where they were asked for. */
    fun takePicked(uris: List<Uri>) {
        val f = pickFor
        pickFor = PickFor.CLIP
        if (uris.isEmpty()) return
        val at = controller.positionMs
        when (f) {
            PickFor.CLIP -> if (portraitNow) vm.addMediaAt(uris, at) { begins -> scope.launch { withFrameNanos { }; withFrameNanos { }; controller.seekToGlobal(begins) } } else vm.addMedia(uris)
            PickFor.BIN -> vm.addToBin(uris)
            PickFor.LAYER -> uris.forEach { if (ImageToVideo.isImage(context, it)) vm.addImage(it, at) else vm.addOverlay(it, at) }
            PickFor.REPLACE -> replaceClipId?.let { vm.replaceClip(it, uris.first()) }
        }
    }
    val clipPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { takePicked(it) }
    fun pickVideoForExtract() = extractPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))

    /** true = this tool is Pro and the person is not Pro: show the lock message and the Go Pro page. */
    fun locked(): Boolean {
        if (proNow) return false
        vm.toast("Go Pro required")
        showPaywall = true
        return true
    }

    fun withTarget(block: (Clip) -> Unit) {
        val c = vm.targetClip(controller.positionMs)
        if (c == null) vm.toast("Select a clip first") else block(c)
    }

    fun beginRecording() {
        if (recorder.start()) {
            recording = true
            controller.seekToGlobal(0)
            if (!controller.isPlaying) controller.togglePlay()
        } else vm.toast("The microphone could not be started.")
    }

    fun endRecording() {
        val f = recorder.stop()
        recording = false
        controller.pause()
        if (f != null) { vm.setVoice(f); vm.toast("Voice-over added") } else vm.toast("The recording was too short.")
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) beginRecording() else vm.toast("Microphone permission is needed for a voice-over.")
    }

    // Version 24: ONE ad per export (Export -> ad -> ad closed -> export). If the ad cannot load, the export just starts.
    // an export that failed or was cancelled: the next try starts without the ads again
    var retryWithoutAds by remember { mutableStateOf(false) }
    var qualityShown by remember { mutableStateOf(context.getSharedPreferences("editor_layout", android.content.Context.MODE_PRIVATE).getString("quality", null) ?: if (isPro) "1080p" else "720p") }

    fun runExport(q: ExportQuality) {
        controller.pause()
        controller.suspendForExport()
        lastExportQuality = q
        exportReport = null
        exportProgress = 0
        dialog = EditorDialog.Exporting
        exportJob = scope.launch {
            try {
                val out = EditorFiles.newFile(context, "video", "mp4")
                vm.exporter.exportToFile(vm.state.value, q, watermark = !proNow, out = out) { exportProgress = it }
                exportedFile = out
                retryWithoutAds = false
                exportReport = vm.exporter.report      // Version 22.1: shown after EVERY export (mode, reason, layers in the file)
            } catch (e: CancellationException) {
                retryWithoutAds = true
                vm.toast("Export cancelled"); throw e
            } catch (e: Exception) {
                android.util.Log.e("ClipVerseExport", "export failed", e)
                retryWithoutAds = true
                val why = (e as? androidx.media3.transformer.ExportException)?.errorCodeName ?: e.javaClass.simpleName
                vm.toast("Export failed (" + why + "). Please try again.")
                exportReport = vm.exporter.report
            } finally {
                dialog = null
                // bring the preview back
                val st = vm.state.value
                controller.setClips(st.clips); controller.setHeads(st.clips); controller.setAudio(st.audio); controller.setExtraAudios(st.extraAudios); controller.setVoice(st.voice); controller.setOverlays(st.overlays)
            }
        }
    }

    fun startExport(q: ExportQuality) {
        if (q.isPro && locked()) { dialog = null; return }
        qualityShown = q.label
        context.getSharedPreferences("editor_layout", android.content.Context.MODE_PRIVATE).edit().putString("quality", q.label).apply()
        if (com.clipverse.app.core.ads.ExportAd.isShowing) return
        controller.pause()
        dialog = null
        if (retryWithoutAds) { runExport(q); return }
        com.clipverse.app.core.ads.ExportAd.showThen(activityOf(context)) { runExport(q) }
    }

    val generatePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) { controller.pause(); vm.generateFromPhotos(uris) }
    }
    val actions = remember {
        object : EditorActions {
            override fun split() = vm.split(controller.positionMs)
            override fun trim() = withTarget { dialog = EditorDialog.Trim(it.id) }
            override fun importLut() = lutPicker.launch(arrayOf("*/*"))
            override fun removeLut() = vm.setLut(null)
            override fun clipFx() = withTarget { clipFxId = it.id }
            override fun animations() = withTarget { animClipId = it.id }
            override fun mask() = withTarget { maskClipId = it.id }
            override fun effects() = withTarget { fxClipId = it.id }
            override fun retouch() = withTarget { retouchClipId = it.id }
            override fun stabilize() = withTarget { controller.pause(); vm.serverClipTool(it.id, "stabilize") }
            override fun slowmo() = withTarget { slowmoClipId = it.id }
            override fun isolateVoice() = withTarget { controller.pause(); vm.isolateClipVoice(it.id) }
            override fun beatSync() { tab = null; beatDialog = true }
            override fun speed() = withTarget { dialog = EditorDialog.Speed(it.id) }
            override fun volume() = withTarget { dialog = EditorDialog.Volume(it.id) }
            override fun toggleMute() = withTarget { vm.toggleMute(it.id) }
            override fun delete() = withTarget { vm.deleteClip(it.id) }
            override fun duplicate() = withTarget { vm.duplicateClip(it.id) }
            override fun reverse() = withTarget { controller.pause(); vm.reverseClip(it.id) }
            override fun rotate() = vm.rotate()
            override fun transform() {
                val st = vm.state.value
                val c = st.clips.firstOrNull { it.id == st.selectedClipId } ?: run { vm.toast("Select a clip first"); return }
                var acc = 0L
                for (x in st.clips) { if (x.id == c.id) break; acc += x.timelineMs }
                val rel = (controller.positionMs - acc).coerceIn(0L, c.timelineMs)
                xfLive = clipKfLook(c.keyframes, rel).copy(tMs = 0L)
                tab = null
                transformClipId = c.id
            }
            override fun crop() { tab = null; cropSheet = true }
            override fun freeze() {
                if (vm.state.value.clips.isEmpty()) { vm.toast("Add a video first"); return }
                controller.pause(); tab = null; freezeDialog = true
            }
            override fun cover() {
                if (vm.state.value.clips.isEmpty()) { vm.toast("Add a video first"); return }
                controller.pause(); tab = null; coverSheet = true
            }

            override fun musicLibrary() { tab = null; musicReplace = false; musicSheet = true }
            override fun extractAudio() { if (!locked()) pickVideoForExtract() }
            override fun voiceover() { tab = null; voiceDialog = true }
            override fun soundEffects() { controller.pause(); tab = null; sfxDialog = true }
            override fun textToSpeech() { controller.pause(); tab = null; dialog = EditorDialog.Tts }

            override fun addText(kind: TextKind) { dialog = EditorDialog.Text(null, kind) }
            override fun addTextPreset(p: TextPreset) { vm.addTextPreset(p, controller.positionMs) }
            override fun setStyle(i: Int) = vm.setStyle(i)
            override fun setFont(i: Int) = vm.setFont(i)
            override fun setCurve(v: Float) = vm.setTextCurve(v)
            override fun setColor(argb: Int?) = vm.setColor(argb)
            override fun autoCaptions(lang: CaptionLang) { vm.autoCaptions(lang) }
            override fun autoLyrics(lang: CaptionLang) { vm.autoLyrics(lang) }
            override fun translateCaptions(to: String) { vm.translateCaptions(to) }
            override fun aiDub(voiceIndex: Int) { controller.pause(); vm.aiDub(voiceIndex) }
            override fun captionPosition(y: Float) = vm.setCaptionPosition(y)
            override fun captionSize(f: Float) = vm.setCaptionSize(f)
            override fun wordsPerCaption(n: Int) = vm.setWordsPerCaption(n)

            override fun openFilters() { tab = ToolTab.FILTERS }
            override fun toggleMirror() = vm.toggleMirror()
            override fun transitions() {
                tab = null
                val id = vm.nearestCutClipId(controller.positionMs)
                if (id == null) vm.toast("Add another clip first") else transitionClipId = id
            }
            override fun templates() { if (!locked()) { tab = null; templatesSheet = true } }
            override fun autoReframe() { if (!locked()) { controller.pause(); vm.autoReframe() } }
            override fun backgroundRemove() { if (!locked()) { if (state.selectedClipId ?: playClipId == null) vm.toast("Add a clip first") else bgDialog = true } }
            override fun addSticker(emoji: String) { vm.addText(emoji, TextKind.STICKER, controller.positionMs) }
            override fun addAnimatedSticker(emoji: String, loop: Int) { vm.addAnimatedEmoji(emoji, loop, controller.positionMs) }
            override fun gifSearch() { tab = null; gifSearchOpen = true }
            override fun stockMedia() { tab = null; stockOpen = true }
            override fun gifSticker() = gifPicker.launch(arrayOf("image/gif"))
            override fun photoOverlay() = photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            override fun videoOverlay() {
                tab = null
                replaceOverlayId = null
                overlayPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }

            override fun addClip() { tab = null; pickFor = PickFor.CLIP; showMediaPicker = true }
            override fun generateMedia() { tab = null; generatePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            override fun setAdjust(kind: Int, v: Float) = vm.setAdjust(kind, v)
            override fun resetAdjust() = vm.resetAdjust()
            override fun autoEnhance() = vm.autoEnhance()

            override fun setFilter(i: Int) = vm.setFilter(i, controller.positionMs)
            override fun setFilterIntensity(v: Float) = vm.setFilterIntensity(v, controller.positionMs)
        }
    }

    // ================================================================ UI
    // The editor opens upright, the way people hold their phone and know it from other editors. The layout button turns it to landscape
    // (Media | Preview | Properties + timeline) and back; the choice is remembered. ("upright" is a new name: until 5.10 landscape came first for everybody.)
    val layoutPrefs = remember { context.getSharedPreferences("editor_layout", android.content.Context.MODE_PRIVATE) }
    var portraitMode by remember { mutableStateOf(layoutPrefs.getBoolean("upright", true)) }
    val switchLayout: () -> Unit = {
        portraitMode = !portraitMode
        layoutPrefs.edit().putBoolean("upright", portraitMode).apply()
    }
    LaunchedEffect(portraitMode) {
        activityOf(context)?.requestedOrientation =
            if (portraitMode) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    DisposableEffect(Unit) {
        val act = activityOf(context)
        val before = act?.requestedOrientation ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        act?.requestedOrientation = if (portraitMode) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = act?.window?.let { w -> androidx.core.view.WindowCompat.getInsetsController(w, w.decorView) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            act?.requestedOrientation = before
        }
    }
    val land = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    val selClip = state.clips.firstOrNull { it.id == state.selectedClipId }
    val selText = state.texts.firstOrNull { it.id == state.selectedTextId }
    val selOverlay = state.overlays.firstOrNull { it.id == state.selectedOverlayId }
    val selImage = state.images.firstOrNull { it.id == state.selectedImageId }
    val selAudio = state.selectedAudio && state.selectedTrack != null
    val chromaOv = overlayTool?.takeIf { it.second == 3 }?.let { (cid, _) -> state.overlays.firstOrNull { it.id == cid } }
    // the buttons for what is selected (bottom bar in portrait, Properties panel in landscape) + its "Done"
    val ctx: Triple<String, List<CtxItem>, () -> Unit>? = when {
        selAudio -> Triple("Music", audioToolbarItems(
            onVolume = { audioVolumeDialog = true },
            onFade = { audioFadeDialog = true },
            onCutStart = { vm.cutAudio(controller.positionMs, keepAfter = true) },
            onCutEnd = { vm.cutAudio(controller.positionMs, keepAfter = false) },
            onReplace = { musicReplace = true; musicSheet = true },
            onDelete = { vm.removeAudio() },
            onVocals = { controller.pause(); vm.trackVocals(true) },
            onRemoveVocals = { controller.pause(); vm.trackVocals(false) }
        ), { vm.selectAudio(false) })
        selImage != null -> Triple("Photo", imageToolbarItems(
            onSplit = { vm.splitImage(selImage.id, controller.positionMs) },
            onAdjust = { imageAdjustId = selImage.id },
            onRotate = { vm.rotateImage90(selImage.id) },
            onFlip = { vm.flipImage(selImage.id) },
            onReplace = {
                replaceImageId = selImage.id
                imageReplacePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDuplicate = { vm.duplicateImage(selImage.id) },
            onReset = { vm.resetImage(selImage.id) },
            onDelete = { vm.removeImage(selImage.id) },
            onBlend = { blendTarget = true to selImage.id }
        ), { vm.selectImage(null) })
        selOverlay != null -> Triple("Overlay", overlayToolbarItems(
            selOverlay,
            onSplit = { vm.splitOverlay(selOverlay.id, controller.positionMs) },
            onAdjust = { overlayAdjustId = selOverlay.id },
            onSpeed = { overlayTool = selOverlay.id to 1 },
            onMask = { overlayTool = selOverlay.id to 2 },
            onChroma = { overlayTool = selOverlay.id to 3 },
            onAnim = { overlayTool = selOverlay.id to 4 },
            onKeyframe = { vm.toggleOverlayKeyframe(selOverlay.id, controller.positionMs) },
            onRotate = { vm.rotateOverlay90(selOverlay.id) },
            onFlip = { vm.flipOverlay(selOverlay.id) },
            onMute = { vm.toggleOverlayMute(selOverlay.id) },
            onReplace = {
                replaceOverlayId = selOverlay.id
                overlayPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            },
            onDuplicate = { vm.duplicateOverlay(selOverlay.id) },
            onReset = { vm.resetOverlayLook(selOverlay.id) },
            onDelete = { vm.removeOverlay(selOverlay.id) },
            onExtractAudio = { vm.extractOverlayAudio(selOverlay.id) },
            onBlend = { blendTarget = false to selOverlay.id }
        ), { vm.selectClip(null) })
        selClip != null -> Triple("Clip", clipToolbarItems(selClip, actions), { vm.selectClip(null) })
        selText != null -> Triple(if (selText.kind == TextKind.STICKER) "Sticker" else "Text", textToolbarItems(
            onEdit = { dialog = if (selText.kind == TextKind.CAPTION && selText.groupId != 0L) EditorDialog.CaptionWords(selText.groupId) else EditorDialog.Text(selText.id, selText.kind) },
            onStyle = { tab = ToolTab.TEXT },
            onDuplicate = { vm.duplicateText(selText.id) },
            onDelete = { vm.removeText(selText.id) },
            onAnim = if (selText.kind != TextKind.CAPTION) ({ dialog = EditorDialog.TextAnim(selText.id) }) else null,
            onTrack = if (selText.kind != TextKind.CAPTION) ({ controller.pause(); vm.trackText(selText.id) }) else null,
            onUntrack = if (selText.trackPts.isNotEmpty()) ({ vm.clearTrack(selText.id) }) else null
        ), { vm.selectText(null) })
        else -> null
    }
    val onExportTap: () -> Unit = { if (state.clips.isEmpty()) vm.toast("Add a video first") else dialog = EditorDialog.ExportOptions }
    val onTabTap: (ToolTab) -> Unit = { if (it == ToolTab.RATIO) { tab = null; cropSheet = true } else tab = if (tab == it) null else it }
    fun menuItem(label: String, go: () -> Unit): Pair<String, () -> Unit> = Pair(label, go)
    val menuItems: List<Pair<String, () -> Unit>> = listOf(
        menuItem("Project") { tab = null; cropSheet = true },
        menuItem("Media") { actions.addClip() },
        menuItem("Effects") { tab = if (tab == ToolTab.EFFECTS) null else ToolTab.EFFECTS },
        menuItem("Audio") { actions.musicLibrary() },
        menuItem("Text") { actions.addText(TextKind.TEXT) },
        menuItem("Stickers") { tab = if (tab == ToolTab.OVERLAY) null else ToolTab.OVERLAY }
    )
    val onPrevClip: () -> Unit = {
        val pos = controller.positionMs
        var acc = 0L; var target = 0L
        for (c in state.clips) { if (acc < pos - 300L) target = acc; acc += c.timelineMs }
        controller.seekToGlobal(target)
    }
    val onNextClip: () -> Unit = {
        val pos = controller.positionMs
        var acc = 0L; var target = state.totalMs
        for (c in state.clips) { acc += c.timelineMs; if (acc > pos + 50L) { target = acc; break } }
        controller.seekToGlobal(target.coerceAtMost((state.totalMs - 1L).coerceAtLeast(0L)))
    }
    // ---- landscape drag & drop from the Media panel to the timeline (root coordinates)
    var dragEntry by remember { mutableStateOf<MediaBinEntry?>(null) }
    var dragPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var rootOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var timelineBox by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val dropMap = remember { TimelineDropMap() }
    val tlScroll = rememberScrollState()
    val density = LocalDensity.current
    val labelW = 84.dp
    val mainBottomPx = with(density) { 120.dp.toPx() }          // 6 + 34 ruler + 14 gap + 60 strip + a little
    // 0 = not over the timeline, 1 = VIDEO 1 (main track), 2 = BROLL (overlay track)
    fun dropTargetAt(p: androidx.compose.ui.geometry.Offset): Int {
        val b = timelineBox ?: return 0
        if (!b.contains(p)) return 0
        val yIn = p.y - b.top + tlScroll.value
        return if (yIn < mainBottomPx) 1 else 2
    }
    fun dropMsAt(p: androidx.compose.ui.geometry.Offset): Long {
        val b = timelineBox ?: return controller.positionMs
        return dropMap.xToMs(p.x - b.left - with(density) { labelW.toPx() })
    }
    fun dropEntry(e: MediaBinEntry, target: Int, atMs: Long) {
        when (target) {
            1 -> vm.insertMediaAt(e.uri, atMs)
            2 -> if (e.isImage) vm.addImage(e.uri, atMs) else vm.addOverlay(e.uri, atMs)
        }
    }

    val previewView: @Composable (Modifier) -> Unit = { m ->
        PreviewCard(
            transitionOverlay = transitionOverlay,
            chromaOverlay = chromaOv,
            onChromaPick = { id, argb -> vm.setOverlayChromaPick(id, argb) },
            controller = controller, state = state,
            onSelectOverlay = vm::selectOverlay,
            onOverlayGestureStart = vm::beginGesture,
            onOverlayTransform = { id, dx, dy, z, t, at -> vm.transformOverlay(id, dx, dy, z, t, at) },
            onOverlayResize = { id, d, at -> vm.resizeOverlayScale(id, d, at) },
            onSelectImage = vm::selectImage,
            onImageTransform = vm::transformImage,
            onImageResize = vm::scaleImage,
            onSelectText = vm::selectText,
            onTextTransform = vm::transformText,
            modifier = m, flat = !land, look = edgePicture,
            transformXf = if (transformClipId != null) xfLive else null,
            onXfStart = {},
            onXfChange = { xfLive = it },
            onXfEnd = { transformClipId?.let { vm.setClipXf(it, xfLive) } }
        )
    }
    val timelineView: @Composable (Modifier) -> Unit = { m ->
        TimelineView(
            clips = state.clips, selectedClipId = state.selectedClipId,
            positionMs = positionProvider, totalMs = state.totalMs,
            onScrubStart = { controller.pause(); controller.beginScrub() },
            onScrub = controller::seekToGlobal,
            onScrubEnd = controller::endScrub,
            onSelectClip = vm::selectClip,
            onClipAction = { action, clip ->
                vm.selectClip(clip.id)
                when (action) {
                    ClipAction.SPLIT -> vm.split(controller.positionMs)
                    ClipAction.TRIM -> dialog = EditorDialog.Trim(clip.id)
                    ClipAction.DELETE -> vm.deleteClip(clip.id)
                    ClipAction.DUPLICATE -> vm.duplicateClip(clip.id)
                    ClipAction.SPEED -> dialog = EditorDialog.Speed(clip.id)
                }
            },
            modifier = m,
            dropMap = dropMap,
            onAddClip = { actions.addClip() },
            onCutClick = { transitionClipId = it },
            overlays = state.overlays,
            selectedOverlayId = state.selectedOverlayId,
            onSelectOverlay = vm::selectOverlay,
            onMoveOverlay = vm::moveOverlay,
            onResizeOverlay = vm::resizeOverlay,
            images = state.images,
            selectedImageId = state.selectedImageId,
            onSelectImage = vm::selectImage,
            onMoveImage = vm::moveImage,
            onResizeImage = vm::resizeImageBar,
            audio = state.audio,
            extraAudios = state.extraAudios,
            selectedExtraId = state.selectedExtraId,
            onSelectExtra = vm::selectExtraTrack,
            onRemoveExtra = vm::removeTrack,
            onMoveExtra = vm::moveExtraTrack,
            voice = state.voice,
            texts = state.texts,
            selectedTextId = state.selectedTextId,
            onAddAudio = { musicReplace = false; musicSheet = true },
            audioSelected = state.selectedAudio,
            onSelectAudio = { vm.selectAudio(!(state.selectedAudio && state.selectedExtraId == null)) },
            onRemoveAudio = { vm.removeTrack(0L) },
            onRemoveVoice = vm::removeVoice,
            onAddText = { dialog = EditorDialog.Text(null, TextKind.TEXT) },
            onSelectText = { vm.selectText(it.id) },
            onGestureStart = vm::beginGesture,
            onMoveAudio = vm::moveAudio,
            onMoveVoice = vm::moveVoice,
            onMoveText = vm::moveText,
            onResizeText = vm::resizeText
        )
    }
    val transformPanel: @Composable () -> Unit = {
        val tc = state.clips.firstOrNull { it.id == transformClipId }
        TransformPanel(
            xf = xfLive, mirrored = state.mirror, hasKeyframes = (tc?.keyframes?.size ?: 0) > 1,
            onRotate = vm::rotate, onMirror = vm::toggleMirror,
            onReset = { xfLive = ClipKf(0L); transformClipId?.let { vm.setClipXf(it, ClipKf(0L)) } },
            onDone = { transformClipId = null },
            onChange = { xfLive = it },
            onCommit = { transformClipId?.let { vm.setClipXf(it, xfLive) } }
        )
    }
    val chromaPanel: @Composable () -> Unit = {
        chromaOv?.let { co ->
            ChromaKeyPanel(
                overlay = co,
                onReset = { vm.resetOverlayChroma(co.id) },
                onDone = { overlayTool = null },
                onSim = { vm.setOverlayChromaSim(co.id, it) },
                onShadow = { vm.setOverlayChromaShadow(co.id, it) },
                onSmooth = { vm.setOverlayChromaSmooth(co.id, it) },
                onClean = { vm.setOverlayChromaClean(co.id, it) }
            )
        }
    }

    LaunchedEffect(overlayTool) {
        val t = overlayTool
        if (t != null && t.second == 3) { controller.restoreOverlayPreview(); vm.ensureChromaDefault(t.first) }
    }

    var bigPreview by remember { mutableStateOf(false) }          // landscape: the preview fills the screen (panels + timeline hidden)
    // landscape: how much of the height the timeline gets (drag the bar above it); remembered
    val tlPrefs = remember { context.getSharedPreferences("editor_layout", android.content.Context.MODE_PRIVATE) }
    var tlFrac by remember { mutableFloatStateOf(tlPrefs.getFloat("tlFrac", 0.42f).coerceIn(0.25f, 0.72f)) }
    var landColumnH by remember { mutableFloatStateOf(1f) }
    // upright: its own timeline size + scroll
    var upTlFrac by remember { mutableFloatStateOf(tlPrefs.getFloat("upTlFrac", 0.40f).coerceIn(0.24f, 0.64f)) }
    var portColumnH by remember { mutableFloatStateOf(1f) }
    val upTlScroll = rememberScrollState()
    // A low screen shows little more than the first track. A picked-up tile brings the track under it into view, and a new layer brings its own track.
    suspend fun reveal(bottom: androidx.compose.ui.unit.Dp) {
        val view = (if (land) timelineBox?.height else null) ?: return            // (upright: a chosen bar comes into view by itself, see UprightTimeline)
        val to = with(density) { (bottom + 4.dp).toPx() } - view
        if (view > 1f && to > tlScroll.value) tlScroll.animateScrollTo(to.roundToInt())
    }
    LaunchedEffect(dragEntry != null) { if (dragEntry != null) reveal(TimelineLayout.RowsTop + TimelineLayout.AudioH) }
    val layerRows = state.overlays.size to imageLaneMap(state.images).second
    var rowsBefore by remember { mutableStateOf(layerRows) }
    LaunchedEffect(layerRows) {
        val (was, now) = rowsBefore to layerRows; rowsBefore = now
        androidx.compose.runtime.withFrameNanos { }                    // the new track has its place first
        if (now.first > was.first) reveal(TimelineLayout.imageTop(now.first)) else if (now.second > was.second) reveal(TimelineLayout.imageTop(now.first) + TimelineLayout.LaneH * now.second)
    }
    // ---- upright: what the timeline and the bar at the bottom can do
    val edgeWish = remember { mutableStateOf<Pair<Uri, Long>?>(null) }
    LaunchedEffect(Unit) {
        // only the newest wish counts: a finger is faster than the pictures
        androidx.compose.runtime.snapshotFlow { edgeWish.value }.conflate().collect { w -> edgePicture = if (w == null) null else ThumbnailStore.exact(context, w.first, w.second) ?: edgePicture }
    }
    val uprightActs = remember(controller) {
        UprightActions(
            scrubStart = { controller.pause(); controller.beginScrub() }, scrub = controller::seekToGlobal, scrubEnd = controller::endScrub,
            selectClip = vm::selectClip,
            trimClip = { id, from, to, at -> controller.seekToGlobal(at); vm.setTrim(id, from, to); controller.endScrub() },
            edgeLook = { uri, ms -> edgeWish.value = uri?.let { it to ms.coerceAtLeast(0L) } },
            moveClip = vm::moveClip, addClip = { actions.addClip() }, cut = { transitionClipId = it },
            muteAll = { vm.muteAll(vm.state.value.clips.any { it.volume > 0f }) }, cover = { actions.cover() },
            addAudio = { sub = "audio"; actions.musicLibrary() }, addText = { dialog = EditorDialog.Text(null, TextKind.TEXT) },
            gestureStart = vm::beginGesture,
            selectLayer = vm::selectOverlay, moveLayer = vm::moveOverlay, resizeLayer = vm::resizeOverlay,
            selectPhoto = vm::selectImage, movePhoto = vm::moveImage, resizePhoto = vm::resizeImageBar,
            selectSound = vm::chooseSound, moveSound = { id, ms -> if (id == 0L) vm.moveAudio(ms) else vm.moveExtraTrack(id, ms) }, resizeSound = vm::resizeSound,
            moveVoice = vm::moveVoice, removeVoice = vm::removeVoice,
            selectText = { vm.selectText(it) }, moveText = vm::moveText, resizeText = vm::resizeText
        )
    }
    val stickers: () -> Unit = { tab = ToolTab.OVERLAY }
    val captions: () -> Unit = { tab = ToolTab.CAPTIONS }
    val toRoot: () -> Unit = { sub = null }
    val uprightTools = when {
        selClip != null -> UprightTools(
            "clip", uprightClip(
                selClip, actions, onFilters = { tab = ToolTab.FILTERS },
                onReplace = { replaceClipId = selClip.id; pickFor = PickFor.REPLACE; showMediaPicker = true },
                onLayer = { vm.clipToLayer(selClip.id) }
            )
        ) { vm.selectClip(null) }
        selOverlay != null -> UprightTools(
            "layer", ctx!!.second.let { l -> l.take(3) + CtxItem("To main", androidx.compose.material.icons.Icons.Filled.VerticalAlignTop) { vm.layerToMain(selOverlay.id) } + l.drop(3) }, ctx.third
        )
        ctx != null -> UprightTools(ctx.first, ctx.second, ctx.third)
        sub == "audio" -> UprightTools("audio", uprightAudio(actions), toRoot)
        sub == "text" -> UprightTools("text", uprightText(actions, onStyles = { tab = ToolTab.TEXT }, onCaptions = captions, onStickers = stickers), toRoot)
        sub == "overlay" -> UprightTools("overlay", uprightOverlay(actions, onAdd = { pickFor = PickFor.LAYER; showMediaPicker = true }, onStickers = stickers), toRoot)
        sub == "effects" -> UprightTools("effects", uprightEffects(actions, state.mirror), toRoot)
        sub == "ai" -> UprightTools("ai", uprightAi(actions, captions, onAutoCut = { controller.pause(); vm.autoCut() }), toRoot)
        else -> UprightTools("root", uprightRoot(
            onEdit = { vm.targetClip(controller.positionMs)?.let { vm.selectClip(it.id) } ?: vm.toast("Add a video first") },
            onPart = { sub = it }, onCaptions = captions, onFilters = { tab = ToolTab.FILTERS }, onAdjust = { tab = ToolTab.ADJUST },
            onStickers = stickers, onRatio = { cropSheet = true }, onStock = { actions.stockMedia() }
        ))
    }
    // how the edges and the carrying work is said the first three times that somebody chooses a clip
    var hintsShown by remember { mutableIntStateOf(layoutPrefs.getInt("hints", 0)) }
    LaunchedEffect(selClip?.id != null && !land) {
        if (selClip != null && !land && hintsShown <= 3) { hintsShown++; layoutPrefs.edit().putInt("hints", hintsShown).apply() }
    }
    // somebody who knows the editor from before 5.11 finds it turned: say where the old layout is, once
    LaunchedEffect(Unit) {
        if (layoutPrefs.contains("upright")) return@LaunchedEffect
        layoutPrefs.edit().putBoolean("upright", true).apply()
        if (layoutPrefs.contains("portrait") || withContext(Dispatchers.IO) { ProjectStore.list(context).size > 1 }) vm.toast("The editor opens upright now. The phone sign at the top turns it to landscape.")
    }
    LaunchedEffect(ctx == null) { if (ctx != null) sub = null }          // after a chosen thing is let go the first level is there again
    BackHandler(enabled = !land && (transformClipId != null || filterPanelOpen || chromaOv != null || ctx != null || sub != null)) {
        when {
            transformClipId != null -> transformClipId = null
            filterPanelOpen -> tab = null
            chromaOv != null -> overlayTool = null
            ctx != null -> ctx.third()
            else -> sub = null
        }
    }
    BackHandler(enabled = bigPreview) { bigPreview = false }
    if (land) {
        // ---------------------------------------------------------------- landscape: the design layout
        Box(Modifier.fillMaxSize().onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0B0B14), Color(0xFF12121D))))
                .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
                .onGloballyPositioned { landColumnH = it.size.height.toFloat().coerceAtLeast(1f) }
        ) {
            LandTopBar(
                onBack = leave, canUndo = canUndo, canRedo = canRedo, onUndo = vm::undo, onRedo = vm::redo,
                onExport = onExportTap, menu = menuItems, onSwitchLayout = switchLayout
            )
            BoxWithConstraints(Modifier.weight(if (bigPreview) 1f else 1f - tlFrac).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)) {
            // no black bars at the sides: the preview panel is only as wide as the video; the rest goes to Media / Properties
            val videoH = (maxHeight - 46.dp).coerceAtLeast(60.dp)
            val maxPreviewW = (maxWidth - 16.dp - 330.dp).coerceAtLeast(300.dp)
            val fitW = (videoH * outputAspect(state) + 12.dp).coerceIn(300.dp, maxPreviewW)
            Row(Modifier.fillMaxSize()) {
                if (!bigPreview) MediaPanel(
                    entries = mediaEntries(vm.mediaBin, state),
                    onImport = { tab = null; pickFor = PickFor.BIN; showMediaPicker = true },
                    onTap = { e -> vm.insertMediaAt(e.uri, controller.positionMs) },        // tap = add at the playhead
                    onDragStart = { e, p -> controller.pause(); dragEntry = e; dragPos = p },
                    onDrag = { d -> dragPos += d },
                    onDragEnd = {
                        val e = dragEntry
                        if (e != null) {
                            val t = dropTargetAt(dragPos)
                            if (t != 0) dropEntry(e, t, dropMsAt(dragPos)) else vm.toast("Drop it on the timeline (VIDEO 1 or BROLL)")
                        }
                        dragEntry = null
                    },
                    onDragCancel = { dragEntry = null },
                    modifier = Modifier.weight(0.45f).fillMaxHeight()
                )
                if (!bigPreview) Spacer(Modifier.width(8.dp))
                Column((if (bigPreview) Modifier.weight(1f) else Modifier.width(fitW)).fillMaxHeight().lPanel()) {
                    previewView(Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp))
                    PlaybackRow(
                        positionMs = positionProvider, totalMs = state.totalMs, isPlaying = controller.isPlaying,
                        canUndo = canUndo, canRedo = canRedo,
                        onPlay = controller::togglePlay, onUndo = vm::undo, onRedo = vm::redo,
                        onPrev = onPrevClip, onNext = onNextClip, compact = true,
                        fullscreen = bigPreview, onFullscreen = { bigPreview = !bigPreview },
                        onPlayLong = { playReport = controller.debugInfo() + "\n\n" + com.clipverse.app.core.util.CrashReport.recentCrumbs(45) }
                    )
                }
                if (!bigPreview) Spacer(Modifier.width(8.dp))
                // every page of this panel begins at its top (the filters opened rolled down when the tools before them had been rolled down)
                val sideScroll = androidx.compose.runtime.key(transformClipId != null, filterPanelOpen, chromaOv != null, ctx?.first) { rememberScrollState() }
                if (!bigPreview) Column(Modifier.weight(0.55f).fillMaxHeight().lPanel().verticalScroll(sideScroll).padding(10.dp)) {
                    when {
                        transformClipId != null -> transformPanel()
                        filterPanelOpen -> FilterPanel(state = state, actions = actions, startOnAdjust = tab == ToolTab.ADJUST, onDone = { tab = null })
                        chromaOv != null -> chromaPanel()
                        else -> PropertiesContent(
                            state = state, selClip = selClip, selText = selText, selTitle = ctx?.first,
                            ctxItems = ctx?.second, onDone = ctx?.third,
                            onEditText = {
                                selText?.let { t -> dialog = if (t.kind == TextKind.CAPTION && t.groupId != 0L) EditorDialog.CaptionWords(t.groupId) else EditorDialog.Text(t.id, t.kind) }
                            },
                            onTextStyle = { tab = ToolTab.TEXT },
                            onTextAnim = { selText?.let { t -> if (t.kind != TextKind.CAPTION) dialog = EditorDialog.TextAnim(t.id) } },
                            onTab = onTabTap,
                            onAddOverlay = { overlayPickerOpen = true },
                            onRatio = { tab = null; cropSheet = true },
                            onFilters = { tab = ToolTab.FILTERS }
                        )
                    }
                }
            }
            }
            // drag this bar up / down: a bigger or smaller timeline (like CapCut)
            if (!bigPreview) Box(
                Modifier.fillMaxWidth().height(14.dp).pointerInput(Unit) {
                    detectVerticalDragGestures(onDragEnd = { tlPrefs.edit().putFloat("tlFrac", tlFrac).apply() }) { c, dy ->
                        c.consume()
                        tlFrac = (tlFrac - dy / landColumnH).coerceIn(0.25f, 0.72f)
                    }
                },
                contentAlignment = Alignment.Center
            ) { Box(Modifier.width(54.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x88FFFFFF))) }
            if (!bigPreview) Box(
                Modifier.weight(tlFrac).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp).lPanel()
                    .onGloballyPositioned { timelineBox = it.boundsInRoot() }
            ) {
                Row(Modifier.fillMaxWidth().verticalScroll(tlScroll)) {
                    TrackLabels(state, Modifier.width(labelW))
                    timelineView(Modifier.weight(1f))
                }
                // scroll bar on the right: shows there are more tracks below, and can be dragged with the thumb
                if (tlScroll.maxValue > 0) {
                    val viewH = timelineBox?.height ?: 1f
                    val contentH = viewH + tlScroll.maxValue
                    val thumbH = (viewH * viewH / contentH).coerceAtLeast(with(density) { 36.dp.toPx() })
                    val thumbY = (viewH - thumbH) * tlScroll.value / tlScroll.maxValue.toFloat()
                    Box(
                        Modifier.align(Alignment.TopEnd)
                            .offset { androidx.compose.ui.unit.IntOffset(0, thumbY.roundToInt()) }
                            .width(22.dp).height(with(density) { thumbH.toDp() })
                            .pointerInput(Unit) {
                                detectVerticalDragGestures { c, dy ->
                                    c.consume()
                                    val vh = timelineBox?.height ?: 1f
                                    val ch = vh + tlScroll.maxValue
                                    tlScroll.dispatchRawDelta(dy * ch / vh)
                                }
                            },
                        contentAlignment = Alignment.TopEnd
                    ) { Box(Modifier.padding(end = 3.dp).width(5.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color(0x99B8A4FF))) }
                }
                // while dragging: the track that will get it lights up, and a line shows where it will go
                val dragging = dragEntry
                if (dragging != null) {
                    val tgt = dropTargetAt(dragPos)
                    val b = timelineBox
                    if (tgt != 0 && b != null) {
                        val bandTop = if (tgt == 1) 54.dp else 120.dp
                        val bandH = if (tgt == 1) 62.dp else 44.dp
                        val scrollDp = with(density) { tlScroll.value.toDp() }
                        Box(
                            Modifier.offset(y = bandTop - scrollDp).fillMaxWidth().height(bandH)
                                .background(LGradA.copy(alpha = 0.22f)).border(2.dp, LGradA, RoundedCornerShape(6.dp))
                        ) {
                            Text(
                                if (tgt == 1) "Drop on VIDEO 1  •  ${formatTime(dropMsAt(dragPos))}" else (if (dragging.isImage) "Drop as photo layer (BROLL)" else "Drop on BROLL  •  ${formatTime(dropMsAt(dragPos))}"),
                                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        val xDp = with(density) { (dragPos.x - b.left).toDp() }
                        Box(Modifier.offset(x = xDp).width(2.dp).fillMaxHeight().background(Color.White))
                    }
                }
            }
        }
        // the tile under the finger while dragging
        dragEntry?.let { e ->
            val p = dragPos - rootOrigin
            Box(
                Modifier.offset { androidx.compose.ui.unit.IntOffset((p.x - with(density) { 45.dp.toPx() }).roundToInt(), (p.y - with(density) { 28.dp.toPx() }).roundToInt()) }
                    .size(90.dp, 56.dp).clip(RoundedCornerShape(8.dp)).border(2.dp, Color.White, RoundedCornerShape(8.dp))
                    .graphicsLayer { alpha = 0.85f }
            ) { MediaThumb(e, Modifier.fillMaxSize()) }
        }
        }
    } else Column(
        Modifier.fillMaxSize().background(Up.Bg)
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
            .onGloballyPositioned { portColumnH = it.size.height.toFloat().coerceAtLeast(1f) }
    ) {
        // ---------------------------------------------------------------- upright: the arrangement that people know from other phone editors
        if (!bigPreview) UprightTopBar(quality = qualityShown, onClose = leave, onSwitchLayout = switchLayout, onQuality = onExportTap, onExport = onExportTap)
        val showTl = !bigPreview && chromaOv == null && !filterPanelOpen          // hidden while Chroma key / Filters are open (more room)
        previewView(Modifier.weight(if (showTl) 1f - upTlFrac else 1f).fillMaxWidth().heightIn(min = 130.dp))
        UprightPlayRow(
            positionMs = positionProvider, totalMs = state.totalMs, isPlaying = controller.isPlaying, canUndo = canUndo, canRedo = canRedo, big = bigPreview,
            onPlay = controller::togglePlay, onPlayLong = { playReport = controller.debugInfo() + "\n\n" + com.clipverse.app.core.util.CrashReport.recentCrumbs(45) },
            onUndo = vm::undo, onRedo = vm::redo, onBig = { bigPreview = !bigPreview }
        )
        if (showTl) {
            // pull this bar up / down: more room for the tracks or for the picture
            Box(
                Modifier.fillMaxWidth().height(12.dp).pointerInput(Unit) {
                    detectVerticalDragGestures(onDragEnd = { tlPrefs.edit().putFloat("upTlFrac", upTlFrac).apply() }) { c, dy ->
                        c.consume()
                        upTlFrac = (upTlFrac - dy / portColumnH).coerceIn(0.24f, 0.64f)
                    }
                },
                contentAlignment = Alignment.Center
            ) { Box(Modifier.width(34.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) }
            UprightTimeline(
                state, positionProvider, upTlScroll, uprightActs, Modifier.weight(upTlFrac).fillMaxWidth(),
                hint = if (selClip != null && hintsShown in 1..3) (if (state.clips.size > 1) "Pull a white edge to cut the clip. Hold a clip to move it." else "Pull a white edge to cut the clip.") else null
            )
        }
        if (!bigPreview) when {
            transformClipId != null -> transformPanel()
            filterPanelOpen -> FilterPanel(state = state, actions = actions, startOnAdjust = tab == ToolTab.ADJUST, onDone = { tab = null })
            chromaOv != null -> chromaPanel()
            else -> UprightToolbar(uprightTools)
        }
    }

    // ================================================================ sheets + dialogs
    tab?.takeIf { it != ToolTab.FILTERS && it != ToolTab.ADJUST }?.let { t -> ToolSheet(t, state, isPro, actions, onDismiss = { tab = null }, title = if (!land && t == ToolTab.OVERLAY) "Stickers" else t.label) }

    // ---- Version 19: transition picker for a cut
    transitionClipId?.let { tid ->
        val idx = state.clips.indexOfFirst { it.id == tid }
        val lc = state.clips.getOrNull(idx)
        if (lc != null && idx < state.clips.lastIndex) {
            // live preview: after a pick or a slider move, play the cut (debounced, so a slider drag does not restart it all the time)
            LaunchedEffect(tid, lc.transition, lc.transitionMs) {
                if (lc.transition == 0) return@LaunchedEffect
                delay(300)
                val cutMs = state.clips.take(idx + 1).sumOf { it.timelineMs }
                val ov = overlapCutsOf(state.clips).firstOrNull { it.endMs == cutMs && it.nextId == state.clips[idx + 1].id } ?: return@LaunchedEffect
                controller.seekToGlobal((ov.startMs - 700L).coerceAtLeast(0L))
                if (!controller.isPlaying) controller.togglePlay()
                delay(ov.lenMs + 1400L)
                controller.pause()
            }
            TransitionSheet(
                leftClip = lc,
                rightClip = state.clips.getOrNull(idx + 1),
                applyAll = transitionApplyAll,
                onPick = { vm.setTransition(tid, it, transitionApplyAll) },
                onDuration = { vm.setTransitionDuration(tid, it, transitionApplyAll) },
                onApplyAll = { on -> transitionApplyAll = on; if (on) vm.applyTransitionToAll(tid) },
                onMatchingFx = { fx -> vm.setClipFx(tid, fx) },
                onToast = vm::toast,
                onDismiss = { transitionClipId = null; controller.pause() }
            )
        } else { transitionClipId = null }
    }

    if (overlayPickerOpen) {
        OverlayPickerSheet(
            onVideo = { overlayPickerOpen = false; actions.videoOverlay() },
            onPhoto = { overlayPickerOpen = false; actions.photoOverlay() },
            onSticker = { overlayPickerOpen = false; tab = ToolTab.OVERLAY },          // sticker + animated sticker + GIF list
            onText = { overlayPickerOpen = false; dialog = EditorDialog.Text(null, TextKind.TEXT) },
            onDismiss = { overlayPickerOpen = false }
        )
    }

    if (musicSheet) {
        MusicLibrarySheet(
            tracks = library,
            onDismiss = { musicSheet = false; musicReplace = false },
            onPickFromDevice = { musicPicker.launch(arrayOf("audio/*")) },
            onExtractFromVideo = { if (!locked()) pickVideoForExtract() },
            onUse = { if (musicReplace) vm.replaceSelectedTrack(it) else vm.useTrack(it); musicReplace = false; musicSheet = false },
            onSafeMusic = { musicSheet = false; safeMood = "happy"; safeMusic = true }
        )
    }
    if (safeMusic) {
        com.clipverse.app.feature.sounds.SoundSheet(
            onUse = { s, file ->
                safeMusic = false
                scope.launch {
                    vm.toast("Adding the sound...")
                    try {
                        val f = com.clipverse.app.feature.sounds.SafeMusicFiles.keep(context, MusicLibrary.dir(context), s, file)
                        val track = LibraryTrack(f, f.nameWithoutExtension, MusicLibrary.durationOf(f))
                        if (musicReplace) vm.replaceSelectedTrack(track) else vm.useTrack(track)
                        vm.refreshLibrary()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        vm.toast(e.message?.takeIf { it.endsWith(".") } ?: "The sound could not be added. Try again.")
                    }
                    musicReplace = false
                }
            },
            onClose = { safeMusic = false; musicReplace = false },
            first = if (safeMood == "happy") com.clipverse.app.feature.sounds.SoundTab.YOU else com.clipverse.app.feature.sounds.SoundTab.MOODS,
            phone = false, startMood = safeMood
        )
    }
    if (bgDialog) {
        BgRemoveDialog(
            onPick = { mode -> bgDialog = false; (state.selectedClipId ?: playClipId)?.let { vm.removeBackground(it, mode) } },
            onDismiss = { bgDialog = false }
        )
    }
    if (audioVolumeDialog) {
        state.selectedTrack?.let { a -> AudioVolumeDialog(a.volume, onApply = { vm.setAudioVolume(it); audioVolumeDialog = false }, onDismiss = { audioVolumeDialog = false }) }
    }
    playReport?.let { rep ->
        val clip = androidx.compose.ui.platform.LocalClipboardManager.current
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { playReport = null },
            title = { Text("Play report") },
            text = { Text(rep.takeLast(3500), fontSize = 10.sp, modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(rep)); playReport = null }) { Text("Copy") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { playReport = null }) { Text("Close") } }
        )
    }
    slowmoClipId?.let { id ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { slowmoClipId = null },
            title = { Text("Smooth slow-mo") },
            text = { Text("New in-between frames are made on the ClipVerse server, so the slow motion stays smooth. Clips up to 10 seconds. It can take a few minutes.") },
            confirmButton = {
                Row {
                    androidx.compose.material3.TextButton(onClick = { slowmoClipId = null; controller.pause(); vm.serverClipTool(id, "slowmo", 2) }) { Text("2x slower") }
                    androidx.compose.material3.TextButton(onClick = { slowmoClipId = null; controller.pause(); vm.serverClipTool(id, "slowmo", 4) }) { Text("4x slower") }
                }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { slowmoClipId = null }) { Text("Cancel") } }
        )
    }
    aiTask?.let { t ->
        androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter) {
            Row(
                Modifier.padding(top = 56.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xEE1E1B33)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(t, color = Color.White, fontSize = 13.sp)
                androidx.compose.material3.TextButton(onClick = { vm.cancelAiTask() }) { Text("Cancel", color = Color(0xFFFF8FA3)) }
            }
        }
    }
    retouchClipId?.let { id ->
        val c = state.clips.firstOrNull { it.id == id }
        if (c != null) {
            LaunchedEffect(id) {
                val start = vm.state.value.clips.takeWhile { it.id != id }.sumOf { it.timelineMs }
                val pos = controller.positionMs
                if (pos < start || pos >= start + c.timelineMs) controller.seekToGlobal(start + minOf(500L, c.timelineMs / 2))
            }
            RetouchSheet(clip = c, onChange = { key, f -> vm.setClipMask(id, key, f) }, onDismiss = { retouchClipId = null })
        } else { retouchClipId = null }
    }

    fxClipId?.let { id ->
        val c = state.clips.firstOrNull { it.id == id }
        if (c != null) {
            // play the clip with its effect after a pick
            var fxPlay by remember { mutableStateOf(0) }
            LaunchedEffect(fxPlay) {
                if (fxPlay == 0) return@LaunchedEffect
                delay(250)
                val start = vm.state.value.clips.takeWhile { it.id != id }.sumOf { it.timelineMs }
                val pos = controller.positionMs
                if (pos < start || pos >= start + c.timelineMs - 300) controller.seekToGlobal(start)
                if (!controller.isPlaying) controller.togglePlay()
                delay(minOf(c.timelineMs, 3000L))
                controller.pause()
            }
            EffectsSheet(
                clip = c,
                onPick = { fx, all -> vm.setClipEffect(id, fx, all); if (fx != null) fxPlay++ },
                onAmount = { a, all -> vm.setClipEffectAmount(id, a, all) },
                onDismiss = { fxClipId = null; controller.pause() }
            )
        } else { fxClipId = null }
    }

    maskClipId?.let { id ->
        val c = state.clips.firstOrNull { it.id == id }
        if (c != null) {
            // show the masked clip while the panel is open
            LaunchedEffect(id) {
                val start = vm.state.value.clips.takeWhile { it.id != id }.sumOf { it.timelineMs }
                val pos = controller.positionMs
                if (pos < start || pos >= start + c.timelineMs) controller.seekToGlobal(start + minOf(500L, c.timelineMs / 2))
            }
            MaskSheet(clip = c, onChange = { key, f -> vm.setClipMask(id, key, f) }, onDismiss = { maskClipId = null })
        } else { maskClipId = null }
    }

    animClipId?.let { id ->
        val idx = state.clips.indexOfFirst { it.id == id }
        val c = state.clips.getOrNull(idx)
        if (c != null) {
            // live preview: play the start (In / Combo) or the end (Out) of the clip once the pick / slider settles
            LaunchedEffect(animPreview) {
                if (animPreview.second == 0) return@LaunchedEffect
                delay(250)
                val cc = vm.state.value.clips.firstOrNull { it.id == id } ?: return@LaunchedEffect
                val start = vm.state.value.clips.takeWhile { it.id != id }.sumOf { it.timelineMs }
                val end = start + cc.timelineMs
                val inMs = if (cc.animInMs > 0) cc.animInMs else ClipAnims.DEFAULT_MS
                val outMs = if (cc.animOutMs > 0) cc.animOutMs else ClipAnims.DEFAULT_MS
                val (from, playMs) = if (animPreview.first == 1) (end - outMs - 500L).coerceAtLeast(start) to (outMs + 500L)
                    else start to (inMs + 600L)
                controller.seekToGlobal(from)
                if (!controller.isPlaying) controller.togglePlay()
                delay(playMs.coerceAtMost(4000L))
                controller.pause()
            }
            AnimationSheet(
                clip = c,
                onPick = { slot, a -> vm.setClipAnim(id, slot, a); if (a != null) animPreview = slot to animPreview.second + 1 },
                onDuration = { slot, ms -> vm.setClipAnimMs(id, slot, ms); animPreview = slot to animPreview.second + 1 },
                onDismiss = { animClipId = null; controller.pause() }
            )
        } else { animClipId = null }
    }

    clipFxId?.let { id ->
        state.clips.firstOrNull { it.id == id }?.let { c ->
            ClipFxDialog(
                clip = c, hasVoiceOver = state.voice != null, voiceOverFx = state.voice?.voiceFx ?: 0,
                onVoiceFx = { vm.setClipVoiceFx(id, it) }, onVoiceOverFx = vm::setVoiceOverFx,
                onDenoise = { vm.toggleDenoise(id) },
                onCurve = { curve -> vm.applySpeedCurve(id, curve); clipFxId = null },
                onMotion = { vm.setMotion(id, it) },
                onFx = { vm.setClipFx(id, it) },
                onEq = { vm.setClipEq(id, it) },
                onKeyframes = { clipKfId = id; clipFxId = null },
                onDismiss = { clipFxId = null }
            )
        } ?: run { clipFxId = null }
    }
    blendTarget?.let { (isImage, id) ->
        val cur = if (isImage) state.images.firstOrNull { it.id == id }?.blend else state.overlays.firstOrNull { it.id == id }?.blend
        if (cur == null) blendTarget = null
        else BlendDialog(
            current = cur,
            onPick = { if (isImage) vm.setImageBlend(id, it) else vm.setOverlayBlend(id, it) },
            onDismiss = { blendTarget = null }
        )
    }
    clipKfId?.let { id ->
        state.clips.firstOrNull { it.id == id }?.let { c ->
            val start = state.clips.takeWhile { it.id != id }.sumOf { it.timelineMs }
            val rawRel = controller.positionMs - start
            val inside = rawRel in 0L..c.timelineMs
            val rel = rawRel.coerceIn(0L, maxOf(0L, c.timelineMs))
            ClipKeyframeDialog(
                clip = c, relMs = rel, inside = inside,
                onSet = { s, x, y -> vm.setClipKeyframe(id, rel, s, x, y) },
                onRemove = { vm.removeClipKeyframe(id, rel) },
                onClear = { vm.clearClipKeyframes(id) },
                onDismiss = { clipKfId = null }
            )
        } ?: run { clipKfId = null }
    }
    if (stockOpen) {
        StockDialog(onPick = { g, isVideo -> vm.addStock(g.url, isVideo); stockOpen = false }, onDismiss = { stockOpen = false })
    }
    if (gifSearchOpen) {
        GifSearchDialog(onPick = { g -> vm.addGifFromUrl(g.gif, controller.positionMs); gifSearchOpen = false }, onDismiss = { gifSearchOpen = false })
    }
    if (beatDialog) {
        BeatSyncDialog(onApply = { vm.beatSync(it); beatDialog = false }, onDismiss = { beatDialog = false })
    }
    if (sfxDialog) {
        SoundFxDialog(onPick = { sfxDialog = false; vm.addSoundFx(it, controller.positionMs) }, onDismiss = { sfxDialog = false })
    }
    if (freezeDialog) {
        FreezeDialog(
            onApply = { sec -> freezeDialog = false; vm.freeze(controller.positionMs, sec) },
            onDismiss = { freezeDialog = false }
        )
    }
    if (coverSheet) {
        CoverSheet(
            clips = state.clips, totalMs = state.totalMs, initialMs = state.coverMs,
            onSeek = { controller.seekToGlobal(it) },
            onSet = { vm.setCover(it); coverSheet = false; vm.toast("Cover set") },
            onDismiss = { coverSheet = false }
        )
    }
    if (audioFadeDialog) {
        state.selectedTrack?.let { a ->
            AudioFadeDialog(
                a.fadeInMs, a.fadeOutMs, a.barLengthMs(state.totalMs),
                onApply = { fi, fo -> vm.setAudioFade(fi, fo); audioFadeDialog = false; vm.toast("Fade applied") },
                onDismiss = { audioFadeDialog = false }
            )
        } ?: run { audioFadeDialog = false }
    }
    overlayAdjustId?.let { id ->
        state.overlays.firstOrNull { it.id == id }?.let { o ->
            OverlayAdjustDialog(
                o,
                onOpacity = { vm.setOverlayOpacity(id, it, controller.positionMs) },
                onVolume = { vm.setOverlayVolume(id, it) },
                onFadeIn = { vm.setOverlayFadeIn(id, it) },
                onFadeOut = { vm.setOverlayFadeOut(id, it) },
                onDismiss = { overlayAdjustId = null }
            )
        }
    }
    overlayTool?.let { (id, tool) ->
        state.overlays.firstOrNull { it.id == id }?.let { o ->
            val close = { overlayTool = null }
            when (tool) {
                1 -> OverlaySpeedDialog(o, onSpeed = { vm.setOverlaySpeed(id, it) }, onDismiss = close)
                2 -> OverlayMaskDialog(o, onMask = { vm.setOverlayMask(id, it) }, onDismiss = close)
                3 -> Unit      // Version 22: Chroma key is now a bottom panel + a picker on the preview (see below), not a dialog
                4 -> OverlayAnimDialog(
                    o,
                    onIn = { vm.setOverlayAnim(id, it, null) },
                    onOut = { vm.setOverlayAnim(id, null, it) },
                    onMs = { vm.setOverlayAnimMs(id, it) },
                    onDismiss = close
                )
                else -> Unit
            }
        }
    }
    imageAdjustId?.let { id ->
        state.images.firstOrNull { it.id == id }?.let { l ->
            ImageAdjustDialog(
                layer = l,
                onOpacity = { vm.setImageOpacity(id, it) },
                onMask = { vm.setImageMask(id, it) },
                onDismiss = { imageAdjustId = null }
            )
        }
    }
    if (cropSheet) CropSheet(state.crop, onPick = { vm.setCrop(it) }, onDismiss = { cropSheet = false }, fit = state.fitMode, onFit = vm::setFitMode)
    if (templatesSheet) {
        TemplatesSheet(
            onPick = {
                vm.applyTemplate(it, controller.positionMs); templatesSheet = false
                // the template's music mood: offer matching Safe music right away (only if there is no music yet)
                if (it.mood != null && vm.state.value.audio == null) { safeMood = it.mood; musicReplace = false; safeMusic = true }
            },
            onDismiss = { templatesSheet = false }
        )
    }
    if (voiceDialog) {
        VoiceDialog(
            recording = recording, hasVoice = state.voice != null,
            onStart = {
                if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) beginRecording() else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
            },
            onStop = { endRecording(); voiceDialog = false },
            onRemove = { vm.removeVoice() },
            onDismiss = { voiceDialog = false }
        )
    }
    if (showPaywall) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showPaywall = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) { com.clipverse.app.core.ui.WholeScreen(); com.clipverse.app.feature.pro.PaywallScreen(onClose = { showPaywall = false }) }
    }
    if (showMediaPicker) {
        MediaPickerSheet(
            onPicked = { showMediaPicker = false; takePicked(it) },
            onDismiss = { showMediaPicker = false; pickFor = PickFor.CLIP },
            maxItems = when (pickFor) { PickFor.LAYER -> TimelineLayout.MaxOverlays; PickFor.REPLACE -> 1; else -> 20 },
            onSystemPicker = {
                showMediaPicker = false
                clipPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }
        )
    }
    exportReport?.let { rep ->
        ExportReportDialog(
            report = rep,
            onRetrySoftware = {
                val q = lastExportQuality
                exportReport = null
                if (q != null) { exportedFile = null; vm.exporter.forceCompat = true; runExport(q) }   // same export again: no second ad
            },
            onContinue = { exportReport = null }
        )
    }
    exportedFile?.takeIf { exportReport == null }?.let { f ->
        ExportDoneDialog(
            isPro = proNow,
            onPost = {
                exportedFile = null
                val cm = vm.state.value.let { it.coverMs.coerceIn(0L, it.totalMs) }
                // the post names the sound of this video (free music is never muted; with several, the one that has to be checked counts)
                com.clipverse.app.feature.sounds.SoundHub.exportSound = vm.state.value.let { st ->
                    val refs = listOfNotNull(st.audio, *st.extraAudios.toTypedArray()).map { a ->
                        a.uri.path?.let { com.clipverse.app.feature.sounds.SafeMusicFiles.soundOf(context, java.io.File(it)) }
                    }
                    if (refs.isNotEmpty() && refs.all { it != null }) refs.firstOrNull { !com.clipverse.app.feature.sounds.isSafeSoundId(it?.id) } ?: refs.first() else null
                }
                // the project stays in Edit home > Projects after posting (like CapCut)
                onPost(f, if (cm > 0L) cm else -1L)
            },
            onSave = {
                if (locked()) return@ExportDoneDialog
                scope.launch {
                    val ok = try { vm.exporter.saveToGallery(f) != null } catch (e: Exception) { false }
                    vm.toast(if (ok) "Saved to your gallery (Movies/ClipVerse)" else "The video could not be saved.")
                }
            },
            onShare = {
                if (locked()) return@ExportDoneDialog
                scope.launch {
                    val uri = try { vm.exporter.saveToGallery(f) } catch (e: Exception) { null }
                    if (uri == null || uri.scheme != "content") {
                        vm.toast(if (uri == null) "The video could not be saved." else "Saved. Open your gallery to share it.")
                    } else {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(send, "Share video").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            },
            onClose = { exportedFile = null },
            onGif = {
                if (locked()) return@ExportDoneDialog
                gifProgress = 0
                gifJob = scope.launch {
                    try {
                        val gif = EditorFiles.newFile(context, "clip", "gif")
                        GifMaker.mp4ToGif(context, f, gif) { gifProgress = it }
                        val uri = GifMaker.saveToGallery(context, gif)
                        vm.toast(if (uri != null) "GIF saved to your gallery (Pictures/ClipVerse)" else "The GIF could not be saved.")
                    } catch (e: CancellationException) { vm.toast("GIF cancelled"); throw e }
                    catch (e: Exception) { vm.toast("The GIF could not be made.") }
                    finally { gifProgress = -1 }
                }
            }
        )
    }
    if (gifProgress >= 0) ExportProgressDialog(gifProgress, onCancel = { gifJob?.cancel(); gifProgress = -1 })

    when (val d = dialog) {
        is EditorDialog.Trim -> state.clips.firstOrNull { it.id == d.clipId }?.let { c ->
            TrimDialog(c, onApply = { s, e -> vm.setTrim(c.id, s, e); dialog = null }, onDismiss = { dialog = null })
        }
        is EditorDialog.Speed -> state.clips.firstOrNull { it.id == d.clipId }?.let { c ->
            SpeedDialog(c, onApply = { vm.setSpeed(c.id, it); dialog = null }, onDismiss = { dialog = null })
        }
        is EditorDialog.Volume -> state.clips.firstOrNull { it.id == d.clipId }?.let { c ->
            VolumeDialog(c, onApply = { vm.setVolume(c.id, it); dialog = null }, onDismiss = { dialog = null })
        }
        is EditorDialog.CaptionWords -> {
            val words = remember(d.groupId) { vm.captionWords(d.groupId) }
            if (words.isEmpty()) {
                dialog = null
            } else {
                CaptionWordsDialog(words, onApply = { vm.applyCaptionEdit(d.groupId, it); dialog = null }, onDismiss = { dialog = null })
            }
        }
        is EditorDialog.Text -> {
            val existing = d.itemId?.let { id -> state.texts.firstOrNull { it.id == id } }
            TextInputDialog(
                initial = existing?.text ?: "", isNew = existing == null,
                onConfirm = { txt ->
                    if (existing == null) vm.addText(txt, d.kind, controller.positionMs) else vm.updateText(existing.id, txt)
                    dialog = null
                },
                onDelete = existing?.let { e -> { vm.removeText(e.id); dialog = null } },
                onDismiss = { dialog = null }
            )
        }
        EditorDialog.ExportOptions -> ExportOptionsSheet(isPro, onPick = ::startExport, onDismiss = { dialog = null }, onSettings = { f, h -> vm.exporter.fps = f; vm.exporter.highQuality = h })
        is EditorDialog.TextAnim -> state.texts.firstOrNull { it.id == d.itemId }?.let { t ->
            TextAnimDialog(t, onApply = { i, o, l, ms -> vm.setTextAnim(t.id, i, o, l, ms); dialog = null }, onDismiss = { dialog = null })
        }
        EditorDialog.Tts -> TextToSpeechScreen(
            busy = ttsBusy,
            onClose = { if (!ttsBusy) dialog = null },
            onGenerate = { txt, loc, voiceIndex ->
                ttsBusy = true
                vm.addSpeechTrack(txt, loc, voiceIndex, controller.positionMs) { ok ->
                    ttsBusy = false
                    if (ok) dialog = null
                }
            }
        )
        EditorDialog.Exporting -> ExportProgressDialog(exportProgress, onCancel = { exportJob?.cancel() })
        null -> {}
    }
}

// ==================================================================== preview

/**
 * Rounded preview: video + live text/sticker/photo overlays, "00:00 / 00:12" chip (top-right),
 * play/pause button (bottom-centre). Tap the card to play/pause.
 */
@OptIn(UnstableApi::class)
@Composable
private fun PreviewCard(
    transitionOverlay: Boolean = false,
    controller: PreviewController, state: EditorState, modifier: Modifier,
    flat: Boolean = false,                               // upright: from side to side, without a frame
    look: android.graphics.Bitmap? = null,               // shown instead of the player: the picture at an edge that is being pulled
    chromaOverlay: OverlayClip?, onChromaPick: (Long, Int) -> Unit,
    onSelectOverlay: (Long) -> Unit, onOverlayGestureStart: () -> Unit,
    onOverlayTransform: (Long, Float, Float, Float, Float, Long) -> Unit, onOverlayResize: (Long, Float, Long) -> Unit,
    onSelectImage: (Long) -> Unit,
    onImageTransform: (Long, Float, Float, Float, Float) -> Unit,
    onImageResize: (Long, Float) -> Unit,
    onSelectText: (Long) -> Unit,
    onTextTransform: (Long, Float, Float, Float, Float) -> Unit,
    transformXf: ClipKf? = null, onXfStart: () -> Unit = {}, onXfChange: (ClipKf) -> Unit = {}, onXfEnd: () -> Unit = {}
) {
    val aspect = outputAspect(state)

    Box(
        (if (flat) modifier.background(Color.Black) else modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black).border(1.dp, Color(0xFF26263A), RoundedCornerShape(18.dp)))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { controller.togglePlay() },
        contentAlignment = Alignment.Center
    ) {
        // inner box = exact video rectangle, so overlays line up with the exported video
        BoxWithConstraints(Modifier.aspectRatio(aspect)) {
            // without the effect pipeline (see PreviewController.plain) the view itself makes the shape of the project
            val fills = cropAspect(state.crop) != null && state.fitMode == 0 && state.rotation % 180 == 0
            key(controller.viewVersion) {
                AndroidView(
                    factory = { ctx ->
                        // TextureView layout: shows the picture reliably inside rounded/clipped cards
                        (android.view.LayoutInflater.from(ctx).inflate(com.clipverse.app.R.layout.editor_player, null) as PlayerView).apply {
                            useController = false
                            player = controller.player
                            controller.playerView = this
                        }
                    },
                    update = { pv ->
                        if (pv.player !== controller.player) pv.player = controller.player      // the player is replaced when effects change
                        // turned 90 / 270 degrees: the box already has the turned shape, so the picture FILLS it (no small picture in black)
                        val want = if (controller.plain) (if (fills) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT)
                            else if (state.rotation % 180 != 0) AspectRatioFrameLayout.RESIZE_MODE_FILL else AspectRatioFrameLayout.RESIZE_MODE_FIT
                        if (pv.resizeMode != want) pv.resizeMode = want
                    },
                    onRelease = { if (controller.playerView === it) controller.playerView = null; it.player = null },
                    modifier = Modifier.fillMaxSize().onSizeChanged { controller.viewResized() }
                )
            }
            // poster: first frame of the current clip until the player shows its own picture (no black preview)
            if (!controller.hasFrame) {
                val clip = state.clips.firstOrNull()
                var poster by remember(clip?.uri, clip?.startMs) { mutableStateOf<android.graphics.Bitmap?>(null) }
                val ctx = LocalContext.current
                LaunchedEffect(clip?.uri, clip?.startMs) {
                    if (clip != null) poster = ThumbnailStore.frame(ctx, clip.uri, clip.startMs)
                }
                poster?.let {
                    androidx.compose.foundation.Image(
                        it.asImageBitmap(), null,
                        contentScale = if (fills) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            look?.let {
                androidx.compose.foundation.Image(
                    it.asImageBitmap(), null, contentScale = if (fills) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().background(Color.Black)
                )
            }
            // transitions drawn over the player (when the preview has no effect pipeline), from the pictures read ahead
            if (transitionOverlay || controller.plain) {
                var ov by remember { mutableStateOf<TransitionOverlayView?>(null) }
                AndroidView(
                    factory = { c -> TransitionOverlayView(c).also { ov = it } },
                    onRelease = { it.release(); if (ov === it) ov = null },
                    modifier = Modifier.fillMaxSize()
                )
                val cuts = remember(state.clips) { overlapCutsOf(state.clips) }
                LaunchedEffect(cuts) {
                    while (true) {
                        withFrameNanos { }
                        val v = ov ?: continue
                        val t = controller.positionMs
                        val c = cuts.firstOrNull { t >= it.startMs && t < it.endMs }
                        val a = c?.let { controller.headFrames.tailBytes(it, t) }
                        val b = c?.let { controller.headFrames.headBytes(it, t) }
                        if (c == null || a == null || b == null) { v.hide(); continue }
                        v.draw(c.kind, a, b, ((t - c.startMs).toFloat() / c.lenMs.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            val density = LocalDensity.current
            val shortPx = with(density) { min(maxWidth.toPx(), maxHeight.toPx()) }
            val texts = state.texts
            // only the texts that are on screen right now; the list changes a few times in a video, not 60x per second
            val activeTexts by remember(texts) {
                derivedStateOf { val pos = controller.positionMs; texts.filter { pos >= it.startMs && pos < it.endMs } }
            }

            state.images.forEach { l ->
                androidx.compose.runtime.key(l.id) {
                    ImageLayerView(
                        layer = l, controller = controller, selected = state.selectedImageId == l.id,
                        areaW = maxWidth, areaH = maxHeight,
                        onSelect = { onSelectImage(l.id) }, onGestureStart = onOverlayGestureStart,
                        onTransform = { dx, dy, z, t -> onImageTransform(l.id, dx, dy, z, t) },
                        onResizeScale = { d -> onImageResize(l.id, d) }
                    )
                }
            }
            activeTexts.forEach { t ->
                androidx.compose.runtime.key(t.id) {
                    TextLayerView(
                        item = t, selected = state.selectedTextId == t.id, shortPx = shortPx,
                        areaW = maxWidth, areaH = maxHeight,
                        onSelect = { onSelectText(t.id) }, onGestureStart = onOverlayGestureStart,
                        onTransform = { dx, dy, z, r -> onTextTransform(t.id, dx, dy, z, r) },
                        positionProvider = { controller.positionMs }
                    )
                }
            }
            state.overlays.forEach { o ->
                key(o.id) {
                    OverlayPreview(
                        controller = controller, overlay = o, selected = o.id == state.selectedOverlayId,
                        areaW = maxWidth, areaH = maxHeight,
                        onSelect = { onSelectOverlay(o.id) }, onGestureStart = onOverlayGestureStart,
                        onTransform = { dx, dy, z, t -> onOverlayTransform(o.id, dx, dy, z, t, controller.positionMs) },
                        onResizeScale = { onOverlayResize(o.id, it, controller.positionMs) }
                    )
                }
            }
            // Chroma key open: the round picker + "Drag to select color" on top of everything; drag anywhere to pick
            chromaOverlay?.let { co ->
                key("chroma${co.id}") {
                    ChromaPickerLayer(
                        controller = controller, overlay = co, areaW = maxWidth, areaH = maxHeight,
                        onGestureStart = onOverlayGestureStart,
                        onPick = { argb -> onChromaPick(co.id, argb) }
                    )
                }
            }
            // Transform open: pinch / drag the main video (on top of everything, takes all touches)
            transformXf?.let { xf -> ClipTransformLayer(xf, onStart = onXfStart, onChange = onXfChange, onEnd = onXfEnd) }
            // the preview had to leave something out: say so, or people think that their work is gone
            if (controller.plain && showsEffects(state)) Text(
                "Filters and effects are not shown here. Your export has them.", color = Color.White, fontSize = 9.sp, lineHeight = 11.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

    }
}

/** Is there anything in the project that only the effect pipeline can show? (The 9:16 shape and the transitions are also made without it.) */
private fun showsEffects(s: EditorState): Boolean =
    gradeRangesOf(s).isNotEmpty() || s.mirror || s.rotation != 0 || s.fitMode != 0 || s.lutPath != null || s.adjBrightness != 0f || s.adjContrast != 0f || s.adjSaturation != 0f ||
        s.adjWarmth != 0f || s.adjTint != 0f || s.adjHue != 0f || s.adjSharpen != 0f || s.adjHighlights != 0f || s.adjShadows != 0f || s.adjFade != 0f || s.adjVignette != 0f || s.adjGrain != 0f ||
        LiveClips().also { it.update(s.clips) }.let { it.hadMotion || it.fx.isNotEmpty() || it.beauty.isNotEmpty() || it.fxLib.isNotEmpty() || it.mask.isNotEmpty() || it.anim.isNotEmpty() }

/** The Activity behind a Compose context (needed to show the export ad). */
private fun activityOf(c: android.content.Context): android.app.Activity? {
    var x: android.content.Context? = c
    while (x is android.content.ContextWrapper) { if (x is android.app.Activity) return x; x = x.baseContext }
    return null
}
