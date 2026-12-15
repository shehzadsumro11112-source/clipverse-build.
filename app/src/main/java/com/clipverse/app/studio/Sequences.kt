package com.clipverse.app.studio

import android.app.AlertDialog
import android.content.res.Configuration
import android.widget.TextView
import com.clipverse.app.R

/*
 * More than one timeline in a project (sequence tab), and a sequence used inside another one as a
 * single clip (nested sequence).
 */

/** Text of the sequence tab above the timeline. */
internal fun StudioActivity.showSequenceName() {
    val tab = findViewById<TextView>(R.id.seqTab) ?: return
    val q = project.currentSequence()
    val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val index = project.sequences.indexOfFirst { it.id == q.id } + 1
    tab.text = if (portrait) "▤ " + index + "/" + project.sequences.size + " ▾" else "▤ " + q.name + " ▾"
}

/** The sequence tab: open, add, rename, nest, delete. */
internal fun StudioActivity.sequenceMenu() {
    stopAll()
    hideClipBar()
    val list = project.sequences.toList()
    val names = list.map {
        (if (it.id == project.current) "● " else "○ ") + it.name + "   " + timecode(project.lengthOf(it.id))
    }
    val actions = listOf("＋ New sequence", "✎ Rename this sequence", "⧉ Nest selected clips (make a sequence of them)",
        "⤓ Put a sequence here as one clip", "✕ Delete a sequence")
    list("Sequences (tap one to open it)", (names + actions).toTypedArray()) { i ->
        if (i < list.size) openSequence(list[i].id)
        else when (i - list.size) {
            0 -> askName("New sequence", "Sequence " + (project.sequences.size + 1)) { name ->
                val q = project.newSequence(name)
                refreshBin()
                openSequence(q.id)
            }
            1 -> askName("Sequence name", project.currentSequence().name) { name ->
                project.renameSequence(project.current, name)
                refreshBin()
                showSequenceName()
            }
            2 -> nestSelected()
            3 -> putSequenceHere()
            else -> deleteSequenceDialog()
        }
    }
}

/** Opens another sequence on the timeline; each keeps its own clips, tracks, markers, undo and playhead. */
internal fun StudioActivity.openSequence(id: Int) {
    if (id == project.current) return
    stopAll()
    hideClipBar()
    timeline.picking = false
    timeline.picked.clear()
    if (!project.switchTo(id, timeline.playhead)) return
    timeline.selectedId = -1
    changed()
    seek(Math.max(0f, Math.min(project.currentSequence().playhead, project.length())))
    refreshBin()
    showSequenceName()
    toast("Sequence: " + project.currentSequence().name)
}

/** Opens the sequence that the selected nested clip shows. */
internal fun StudioActivity.openNestedOfSelected() {
    val asset = project.clip(timeline.selectedId)?.let { project.asset(it.assetId) }
    if (asset == null || !asset.isNested()) {
        toast("Select a nested sequence clip first")
        return
    }
    openSequence(asset.sequence)
}

/** False (with a message) when [asset] is a sequence that cannot go on the open timeline. */
internal fun StudioActivity.nestAllowed(asset: Asset): Boolean {
    if (!asset.isNested() || project.canNest(asset.sequence)) return true
    message("Nested sequence", if (asset.sequence == project.current) "A sequence cannot be put inside itself."
        else "\"" + asset.name + "\" already has this sequence inside it, so it cannot go here (that would be a loop).")
    return false
}

/** Moves the selected clips (with their group and linked sound) into a new sequence, leaving one clip in their place. */
internal fun StudioActivity.nestSelected() {
    val ids = if (timeline.picking && timeline.picked.isNotEmpty()) timeline.picked.toList()
    else project.clip(timeline.selectedId)?.let { listOf(it.id) } ?: emptyList()
    if (ids.isEmpty()) {
        message("Nest clips", "Select a clip first (or tap Select on its bar and pick several), then choose Nest again.")
        return
    }
    askName("Name of the new sequence", "Sequence " + (project.sequences.size + 1)) { name ->
        stopAll()
        timeline.picking = false
        timeline.picked.clear()
        project.remember()
        val made = project.nestClips(ids, name)
        if (made == null) {
            toast("The clips are on locked tracks")
            return@askName
        }
        timeline.selectedId = made.id
        changed()
        refreshBin()
        toast("Nested. To edit inside it, open it from the sequence tab ▤")
    }
}

/** Puts a sequence on the open timeline at the playhead, as one clip (with its sound linked). */
internal fun StudioActivity.putSequenceHere() {
    val choices = project.sequences.filter { project.canNest(it.id) }
    if (choices.isEmpty()) {
        message("Nested sequence", "Make another sequence first (＋ New sequence). A sequence cannot go inside itself.")
        return
    }
    list("Put which sequence here?", choices.map { it.name + "   " + timecode(project.lengthOf(it.id)) }.toTypedArray()) { i ->
        val q = choices[i]
        if (project.lengthOf(q.id) < 0.05f) {
            message("Nested sequence", "\"" + q.name + "\" is empty. Open it and put clips on it first.")
            return@list
        }
        val asset = project.ensureNestAsset(q.id) ?: return@list
        project.refreshNested()
        refreshBin()
        val selected = project.clip(timeline.selectedId)
        val track = if (selected != null && isVideoTrack(selected.track) && !isTitleTrack(selected.track)) selected.track else V1
        onDropAsset(asset.id, track, timeline.playhead)
    }
}

internal fun StudioActivity.deleteSequenceDialog() {
    val others = project.sequences.filter { it.id != project.current }
    if (others.isEmpty()) {
        toast("This is the only sequence")
        return
    }
    list("Delete which sequence?", others.map { it.name }.toTypedArray()) { i ->
        val q = others[i]
        if (project.sequenceInUse(q.id)) {
            message("Delete sequence", "\"" + q.name + "\" is used as a clip on a timeline. Delete those clips first.")
            return@list
        }
        AlertDialog.Builder(this)
            .setTitle("Delete \"" + q.name + "\"?")
            .setMessage("Its clips are removed. The media files stay in the bin.")
            .setPositiveButton("Delete") { _, _ ->
                if (project.deleteSequence(q.id)) {
                    refreshBin()
                    showSequenceName()
                    toast("Sequence deleted")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
