package com.clipverse.app.feature.proeditor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

// Pages of the editor that stand on their own. (ProEditorScreen is as long as one function can be: new pages belong here.)

/** "Movie" and "My effects", and the listening for "Lower the music while somebody speaks". */
@Composable
internal fun MoviePages(tab: ToolTab?, setTab: (ToolTab?) -> Unit, state: EditorState, vm: EditorViewModel, controller: PreviewController) {
    val context = LocalContext.current
    // "lower the music while somebody speaks": listen to the sounds again when one of them changed
    var listening by remember { mutableStateOf(false) }
    LaunchedEffect(Duck.key(state)) {
        if (state.duck <= 0f) { controller.duck = null; return@LaunchedEffect }
        delay(300)
        listening = true
        try { controller.duck = Duck.of(context, state) } finally { listening = false }
    }
    val fxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importMyFx(it) }
    if (tab == ToolTab.MOVIE) MovieSheet(state, listening, change = { k, f -> vm.change(k, f) }, onCredits = { setTab(null); controller.pause(); vm.addCredits(it) }, onDismiss = { setTab(null) })
    if (tab == ToolTab.MYFX) {
        val fx by vm.myFx.collectAsState(); val busy by vm.fxBusy.collectAsState()
        LaunchedEffect(Unit) { vm.refreshMyFx() }
        MyFxSheet(fx, busy, state.lutPath, onAdd = { fxPicker.launch(arrayOf("*/*")) }, onUse = { setTab(null); vm.useMyFx(it, controller.positionMs) },
            onDelete = vm::deleteMyFx, onNoLut = { vm.setLut(null) }, onDismiss = { setTab(null) })
    }
}

/** The transition of one cut. */
@Composable
internal fun TransitionPage(tid: Long, state: EditorState, vm: EditorViewModel, controller: PreviewController, applyAll: Boolean, onApplyAll: (Boolean) -> Unit, onClose: () -> Unit) {
    run {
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
                applyAll = applyAll,
                onPick = { vm.setTransition(tid, it, applyAll) },
                onDuration = { vm.setTransitionDuration(tid, it, applyAll) },
                onApplyAll = { on -> onApplyAll(on); if (on) vm.applyTransitionToAll(tid) },
                onMatchingFx = { fx -> vm.setClipFx(tid, fx) },
                onToast = vm::toast,
                onDismiss = { onClose(); controller.pause() }
            )
        } else SideEffect { onClose() }
    }
}

/** Speed, mask or animation of a video layer. */
@Composable
internal fun OverlayToolPage(id: Long, tool: Int, state: EditorState, vm: EditorViewModel, onClose: () -> Unit) {
    run {
        state.overlays.firstOrNull { it.id == id }?.let { o ->
            val close = onClose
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
}
