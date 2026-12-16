@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import com.clipverse.app.R
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

private const val AUTOSAVE = "AutoSave"

/** Screen set-up, playback, asset bin and editing. Dialogs are in Dialogs.kt, tools in Tools.kt. */
class StudioActivity : Activity(), TimelineView.Listener {

    internal val project = Project()
    internal lateinit var player: PreviewView
    internal lateinit var recorder: PreviewView
    internal lateinit var timeline: TimelineView
    /** the small bar of settings that opens at a tapped clip */
    internal var clipBar: PopupWindow? = null
    private lateinit var playerSeek: SeekBar
    private lateinit var recorderSeek: SeekBar

    private var binTab = VIDEO
    internal var playerAsset: Asset? = null
    private var playerTime = 0f
    private var playerInPoint = -1f
    private var playerOutPoint = -1f
    private var playerPlaying = false
    internal var recorderPlaying = false
        private set
    internal var bigPreview = false
    internal var playerScreen = false     // portrait: the Player is shown instead of the Recorder
    internal var effectsTab = false       // portrait: the Effects are shown instead of the Asset Bin
    internal var toolbarHidden = false
    private var builtPortrait = false
    private var playEnd = -1f
    private var playStartedAt = 0L
    internal val handler = Handler(Looper.getMainLooper())
    private val audio = AudioPlayer()
    internal val background = Executors.newSingleThreadExecutor()
    internal val thumbs = HashMap<Int, Bitmap>()
    internal var pickingClipId = -1
    internal var trackingClipId = -1
    private var autosaveReady = false
    internal var pauseMulticam: (() -> Unit)? = null
    internal val openGroups = HashSet<String>()
    internal var projectName = ""
    internal var exporter: Exporter? = null
    internal val jobs = MainScope()   // AI and audio work, stopped when the screen closes
    internal var pendingAction: (() -> Unit)? = null
    internal var voice: VoiceRecorder? = null
    internal var stopVoice: (() -> Unit)? = null

    private val ticker = object : Runnable {
        override fun run() {
            var t = audio.position()
            view<MeterView>(R.id.meter).set(audio.levelLeft, audio.levelRight)
            // if the audio device never starts, fall back to the wall clock
            val wall = (SystemClock.uptimeMillis() - playStartedAt) / 1000f
            if (playerPlaying) {
                val length = playerAsset?.duration ?: 0f
                if (t >= length || wall > length + 3f) {
                    t = length
                    playerPlaying = false
                    audio.stop()
                }
                playerTime = t
                refreshPlayer()
            } else if (recorderPlaying) {
                val length = if (playEnd > 0f) Math.min(playEnd, project.length()) else project.length()
                if (t >= length || wall > length + 3f) {
                    t = length
                    recorderPlaying = false
                    audio.stop()
                }
                timeline.playhead = t
                timeline.keepPlayheadVisible()
                refreshRecorder()
            }
            if (playerPlaying || recorderPlaying) handler.postDelayed(this, 33)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fonts.init(this)
        setContentView(R.layout.studio_activity)
        // the app targets Android 16, which draws under the camera hole unless asked to keep clear
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            findViewById<View>(android.R.id.content).setOnApplyWindowInsetsListener { v, insets ->
                val i = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
                insets
            }
        }

        volumeControlStream = android.media.AudioManager.STREAM_MUSIC

        AudioCache.cleanUp(applicationContext)
        project.loadDemo()
        for (a in project.assets) prepareAudio(a)
        openGroups.add("Keyers")
        bindScreen()
        select(project.assets[0])
        timeline.playhead = 2f
        updateModeButtons()
        refreshRecorder()
        if (getSharedPreferences("studio", 0).getBoolean("portrait", false)) turnScreen(true)
        offerAutosave(savedInstanceState != null)
    }

    /** Connects the views of the landscape or portrait layout. */
    private fun bindScreen() {
        builtPortrait = isPortraitNow()
        player = view(R.id.player)
        recorder = view(R.id.recorder)
        timeline = view(R.id.timeline)
        playerSeek = view(R.id.playerSeek)
        recorderSeek = view(R.id.recorderSeek)
        timeline.project = project
        timeline.listener = this
        timeline.thumbFor = { asset -> thumbOf(asset) }

        setupMenus()
        setupButtons()
        setupSeekBars()
        setupRecorderTouch()
        setupPlacing()
        setupSearch()
        showBin(binTab)
        showEffects()
        timeline.snapping = StudioPrefs.snap(this)
        timeline.ripple = StudioPrefs.ripple(this)
        applyPreviewPrefs()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPortraitNow() == builtPortrait) return
        stopAll()
        val oldPlayer = player
        val oldRecorder = recorder
        val oldTimeline = timeline
        hideClipBar()
        setContentView(R.layout.studio_activity)
        oldPlayer.shutdown()
        oldRecorder.shutdown()
        view<TimelineView>(R.id.timeline).copyFrom(oldTimeline)
        bindScreen()
        recorder.safeArea = oldRecorder.safeArea
        playerAsset?.let { showPlayerTitle(it) }
        showProjectName()
        updateModeButtons()
        refreshPlayer()
        refreshRecorder()
        window.decorView.requestApplyInsets()
    }

    /** The work is saved on its own whenever the app is left; offer it at the next start. */
    private fun offerAutosave(silently: Boolean) {
        if (!ProjectStore.list(this).contains(AUTOSAVE)) {
            autosaveReady = true
            return
        }
        val restore = {
            loadProject(AUTOSAVE)
            projectName = ""
            showProjectName()
            autosaveReady = true
        }
        if (silently) {
            restore()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Restore your last editing?")
            .setMessage("It was saved automatically.")
            .setCancelable(false)
            .setPositiveButton("Restore") { _: DialogInterface, _: Int -> restore() }
            .setNegativeButton("Start new") { _: DialogInterface, _: Int -> autosaveReady = true }
            .show()
    }

    /** Small picture of a media file for the bin and the timeline. */
    private fun thumbOf(asset: Asset): Bitmap? {
        val known = thumbs[asset.id]
        if (known != null || asset.uri != null || asset.type == AUDIO) return known
        val picture = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
        Art.draw(Canvas(picture), RectF(0f, 0f, 160f, 90f), asset.scene, 1f)
        thumbs[asset.id] = picture
        return picture
    }

    internal fun <T : View> view(id: Int): T {
        val found = findViewById(id) as View
        @Suppress("UNCHECKED_CAST")
        return found as T
    }

    private fun click(id: Int, action: () -> Unit) {
        view<View>(id).setOnClickListener { action() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    override fun onPause() {
        super.onPause()
        hideClipBar()
        stopVoice?.invoke()
        pauseMulticam?.invoke()
        stopAll()
        handler.removeCallbacks(autosaveTick)
        if (autosaveReady) try {
            ProjectStore.save(this, AUTOSAVE, project)
        } catch (e: Exception) {
            android.util.Log.e("ClipVerse", "autosave failed", e)
        }
        player.releaseDecoders()
        recorder.releaseDecoders()
    }

    override fun onResume() {
        super.onResume()
        startAutosave()
        refreshPlayer()
        refreshRecorder()
    }

    override fun onDestroy() {
        hideClipBar()
        jobs.cancel()
        super.onDestroy()
        exporter?.cancelled = true
        audio.stop()
        player.shutdown()
        recorder.shutdown()
        background.shutdown()
    }

    override fun onBackPressed() {
        if (bigPreview) {
            setBig(false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Exit editor?")
            .setMessage("Your work is kept automatically for next time.")
            .setPositiveButton("Exit") { _: DialogInterface, _: Int -> finish() }
            .setNeutralButton("Save") { _: DialogInterface, _: Int -> saveProject() }
            .setNegativeButton("Stay", null)
            .show()
    }

    internal fun prepareAudio(asset: Asset) {
        if (!asset.hasAudio) return
        background.execute {
            AudioCache.prepare(applicationContext, asset)
            runOnUiThread { timeline.invalidate() }
        }
    }

    // ---------- menus and buttons ----------

    private fun setupMenus() {
        menu(R.id.menuFile, { arrayOf("New Project", "Open Project", "Save Project", "Save As", "Import Media",
            "Export Video / Audio", "Save Snapshot (JPG)", "Import Subtitles (SRT)", "Capture from Camera", "New Colour Bars",
            "New Colour Matte") }) {
            when (it) {
                0 -> confirmNew()
                1 -> openProject()
                2 -> saveProject()
                3 -> saveProjectAs()
                4 -> openGallery(false)
                5 -> export()
                6 -> snapshot()
                7 -> pickSubtitles()
                8 -> captureVideo()
                9 -> newGenerated("Colour_Bars", 11)
                else -> newMatte()
            }
        }
        menu(R.id.menuEdit, { arrayOf("Undo", "Redo", "Cut", "Copy", "Paste", "Delete", "Ripple Delete") }) {
            when (it) {
                0 -> undo()
                1 -> redo()
                2 -> cut()
                3 -> copy()
                4 -> paste()
                5 -> delete()
                else -> delete(true)
            }
        }
        menu(R.id.menuView, { arrayOf("Zoom In", "Zoom Out", "Fit Timeline", "Video Scopes",
            "Show / Hide Toolbar", "Safe Area Guides") }) {
            when (it) {
                0 -> timeline.zoom(1.35f)
                1 -> timeline.zoom(0.74f)
                2 -> timeline.fit()
                3 -> scopes()
                4 -> toggleToolbar()
                else -> toggleSafeArea()
            }
            updateStatus()
        }
        menu(R.id.menuClip, { arrayOf("Add to Timeline", "Insert at Playhead", "Overwrite at Playhead",
            "Replace with Bin Clip", "Split", "Delete", "Separate Audio", "Freeze Frame", "Layouter",
            "Colour Correction", "Chroma Key", "Volume / Fade", "Audio Filters", "Speed", "Edit Title",
            "Remove Effects", "Keyframes", "Mask", "Motion Tracker", "Stabilizer", "Slip / Slide / Roll",
            "Close Gaps", "Multicam", "Move / Size (Big Screen)", "Add Video / Photo on Top",
            "Unlink Picture / Sound", "Link Picture / Sound", "Color Matte…", "Create Still Image", "MIX Line (Opacity / Volume)",
            "Select Clips for a Group", "Ungroup", "Clip Colour", "Rename Clip", "Clip Properties",
            "Scene Detection (Split at Shot Changes)", "Add Adjustment Clip", "Loudness (LUFS)",
            "Open Nested Sequence", "Nest Selected Clips") }) {
            clipAction(it)
        }
        menu(R.id.menuMarker, { arrayOf("Add / Remove at Playhead", "Previous Marker", "Next Marker", "Clear All Markers", "Marker List") }) {
            when (it) {
                0 -> toggleMarker()
                1 -> project.previousMarker(timeline.playhead)?.let { t -> seek(t) }
                2 -> project.nextMarker(timeline.playhead)?.let { t -> seek(t) }
                3 -> {
                    project.remember()
                    project.markers.clear()
                    project.markerNotes.clear()
                    changed()
                }
                else -> markerList()
            }
        }
        menu(R.id.menuSequence, { arrayOf("Play / Pause", "Go to Start", "Go to End", "Set In Point",
            "Set Out Point", "Clear In / Out", "Play In to Out", "Audio Mixer", "Sequences / Nest…") + TRACK_MENU }) {
            when (it) {
                0 -> toggleRecorder()
                1 -> seek(0f)
                2 -> seek(project.length())
                3 -> setRange(true)
                4 -> setRange(false)
                5 -> {
                    project.inPoint = -1f
                    project.outPoint = -1f
                    changed()
                }
                6 -> playRange()
                7 -> mixerDialog()
                8 -> sequenceMenu()
                else -> trackMenu(it - 9)
            }
        }
        menu(R.id.menuSettings, { SETTINGS_MENU }) { settingsMenu(it) }
        menu(R.id.menuTools, { arrayOf("Voice Over (Record)", "Video Scopes", "Audio Mixer", "Save Snapshot (JPG)", "Chroma Key", "Multicam",
            "Motion Tracker", "Stabilizer", "Capture from Camera", "Create Proxy Files", "Phone Export Info",
            "Loudness Meter (LUFS)", "Adjustment Clip", "Scene Detection") }) {
            when (it) {
                0 -> voiceOver()
                1 -> scopes()
                2 -> mixerDialog()
                3 -> snapshot()
                4 -> chromaDialog()
                5 -> multicam()
                6 -> startTracking()
                7 -> stabilizeClip()
                8 -> captureVideo()
                9 -> createProxies()
                11 -> loudnessMeter()
                12 -> addAdjustmentClip()
                13 -> sceneDetection()
                else -> message("Phone Export Info", encoderReport())
            }
        }
        menu(R.id.menuAi, { AI_MENU }) { aiMenu(it) }
        menu(R.id.menuExtra, { EXTRA_MENU }) { extraMenu(it) }
        menu(R.id.menuHelp, { arrayOf("How to use", "About") }) {
            if (it == 0) message("How to use",
                "• ＋ Import: add videos, photos and audio\n" +
                "• Audio tab → ＋ Import → Music from a video: takes a gallery video's music\n" +
                "• Long-press a clip and drag it to the timeline\n" +
                "• Drag a clip to move it; drag its gold edges to trim\n" +
                "• Track icons: lock, and show / mute\n" +
                "• V4–V1 and A1–A4: swipe the timeline up or down\n" +
                "• Green screen: put it on V2, select it, open Chroma Key\n" +
                "• Effects panel: tap a group to open it\n" +
                "• Long-press a transition and drop it between two clips\n" +
                "• On the Recorder: drag to move, pinch or drag a corner to size\n" +
                "• ⛶: big screen with arrows, size and front / back buttons\n" +
                "• ↻ Portrait (top left) turns the editor upright\n" +
                "• A video's sound goes to its own A track, linked (∞): Clip › Unlink / Link Picture / Sound\n" +
                "• MIX (timeline): drag the line on a clip to fade the picture or the sound; hold a point to delete it\n" +
                "• Tap a clip: its bar opens there (Settings, Select, Group, Link, Split, Delete, MIX)\n" +
                "• Select, tap the clips you want (e.g. 1 and 3), then ✓ Group: they move, split and delete together\n" +
                "• ＋ Track: add video / audio tracks (up to 8 each)\n" +
                "• Photo tab › ＋ Import: Color Matte, Create Still Image, Adjustment Clip\n" +
                "• Sequence tab ▤ (left of the timecode): more timelines in one project; Nest selected clips makes them one clip; " +
                "Put a sequence here adds another sequence as one clip (tap a sequence in its list to open it)\n" +
                "• Colour Correction: ✨ Auto colour (white balance + levels) and Safe colour (TV broadcast)\n" +
                "• Adjustment Clip: put it above clips and give it colour, LUT, effects or a mask: everything under it changes\n" +
                "• Clip › Clip Colour / Rename Clip / Clip Properties (codec, size, fps of the file)\n" +
                "• Clip › Scene Detection: splits a long video at each shot change (or puts markers)\n" +
                "• Tools › Loudness Meter: shows LUFS and peak, and sets −14 (YouTube / TikTok), −16 or −23 LUFS\n" +
                "• Export › Social media presets: YouTube, Shorts, TikTok, Reels, Instagram, WhatsApp\n" +
                "• Settings › User Settings › Export › Video codec: H.264 or H.265 (smaller files)\n" +
                "• Marker List: search the marker notes\n" +
                "• Urdu: Font ▸ Nastaleeq, or ＋ Import font for your own .ttf (e.g. Jameel Noori Nastaleeq)\n" +
                "• Auto Captions › The spoken word: Pop (grows) makes each word grow as it is spoken\n" +
                "• T1 is the title track: new titles go there, it shows over V4–V1, its videos play without sound\n" +
                "• Settings: System / User / Project Settings\n" +
                "• Hollywood VFX: Settings › System Settings › Effects (fire, sparks, explosions from your phone)\n" +
                "• ◆ Keyframes: set time, move a slider\n" +
                "• ⌖ Tracker: select a clip, then tap the object\n" +
                "• ⊞ Multicam: tap a camera while it plays\n" +
                "• ★ More: filters, effects, stickers, GIF, stock, AutoCut, Beat Sync\n" +
                "• Save keeps the project inside the app")
            else message("About", "VEXORA Creative Studio\nVersion " + com.clipverse.app.BuildConfig.VERSION_NAME + "\nNo watermark")
        }
    }

    private fun menu(id: Int, items: () -> Array<String>, action: (Int) -> Unit) {
        val anchor = view<View>(id)
        anchor.setOnClickListener {
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.setBackgroundColor(0xFF333438.toInt())
            val scroll = android.widget.ScrollView(this)
            scroll.addView(box)
            val popup = PopupWindow(scroll, dp(180), LinearLayout.LayoutParams.WRAP_CONTENT, true)
            popup.setBackgroundDrawable(ColorDrawable(0xFF333438.toInt()))
            popup.elevation = dp(8).toFloat()
            val names = items()
            for (i in names.indices) {
                val item = TextView(this)
                item.text = names[i]
                item.textSize = 12f
                item.setTextColor(0xFFE4E4E6.toInt())
                item.setPadding(dp(12), dp(7), dp(12), dp(7))
                item.setBackgroundResource(R.drawable.studio_menu_bg)
                item.setOnClickListener {
                    popup.dismiss()
                    action(i)
                }
                box.addView(item)
            }
            popup.showAsDropDown(anchor)
        }
    }

    private fun setupButtons() {
        click(R.id.tabVideo) { showBin(VIDEO) }
        click(R.id.tabPhoto) { showBin(PHOTO) }
        click(R.id.tabAudio) { showBin(AUDIO) }
        click(R.id.btnImport) {
            if (binTab == AUDIO) list("Import audio", arrayOf("Music / audio file from this phone", "\uD83C\uDFAC Music from a video (Gallery)")) {
                if (it == 0) openPicker() else extractMusic()
            } else if (binTab == PHOTO) list("Add a picture", arrayOf("Photo / video from this phone", "Color Matte…", "Create Still Image (Recorder frame)", "Adjustment Clip (on the timeline)")) {
                when (it) {
                    0 -> openGallery(false)
                    1 -> colorMatte()
                    3 -> addAdjustmentClip()
                    else -> createStill()
                }
            } else openGallery(false)
        }

        click(R.id.seqTab) { sequenceMenu() }
        click(R.id.tbNew) { confirmNew() }
        click(R.id.tbOpen) { openProject() }
        click(R.id.tbSave) { saveProject() }
        click(R.id.tbUndo) { undo() }
        click(R.id.tbRedo) { redo() }
        click(R.id.tbCut) { cut() }
        click(R.id.tbCopy) { copy() }
        click(R.id.tbPaste) { paste() }
        click(R.id.tbSnap) { toggleSnap() }
        click(R.id.tbRipple) { toggleRipple() }
        click(R.id.tbMarker) { toggleMarker() }
        click(R.id.tbSnapshot) { snapshot() }
        click(R.id.tbScopes) { scopes() }
        click(R.id.tbMixer) { mixerDialog() }
        click(R.id.tbKey) { chromaDialog() }
        click(R.id.tbLayout) { layouterDialog() }
        click(R.id.tbKeys) { keyframeDialog() }
        click(R.id.tbMask) { maskDialog() }
        click(R.id.tbTrack) { startTracking() }
        click(R.id.tbMulticam) { multicam() }
        click(R.id.tbCapture) { captureVideo() }
        click(R.id.tbTrim) { trimDialog() }

        click(R.id.playerPlay) { togglePlayer() }
        click(R.id.playerStop) {
            stopAll()
            playerTime = 0f
            refreshPlayer()
        }
        click(R.id.playerIn) { setSourcePoint(true) }
        click(R.id.playerOut) { setSourcePoint(false) }
        click(R.id.playerAdd) { addSelected(0) }

        click(R.id.recPlay) { toggleRecorder() }
        click(R.id.barPlay) { toggleRecorder() }
        click(R.id.recStop) { seek(0f) }
        for (id in intArrayOf(R.id.recStart, R.id.barStart)) click(id) { seek(0f) }
        for (id in intArrayOf(R.id.recEnd, R.id.barEnd)) click(id) { seek(project.length()) }
        for (id in intArrayOf(R.id.recBack, R.id.barBack)) click(id) { seek(timeline.playhead - 1f / 30f) }
        for (id in intArrayOf(R.id.recForward, R.id.barForward)) click(id) { seek(timeline.playhead + 1f / 30f) }

        click(R.id.btnMix) { toggleMix() }
        click(R.id.btnTrack) { showTrackMenu() }
        findViewById<View>(R.id.btnMix)?.isSelected = timeline.mixMode
        click(R.id.btnZoomIn) {
            timeline.zoom(1.35f)
            updateStatus()
        }
        click(R.id.btnZoomOut) {
            timeline.zoom(0.74f)
            updateStatus()
        }
        click(R.id.btnAdd) { addSelected(0) }
        click(R.id.btnSplit) { split() }
        click(R.id.btnDelete) { delete() }

        click(R.id.toolCut) { cut() }
        click(R.id.toolSplit) { split() }
        click(R.id.toolUndo) { undo() }
        click(R.id.toolRedo) { redo() }
        click(R.id.toolExport) { export() }
        click(R.id.barRecord) { voiceOver() }
    }

    private fun setupSeekBars() {
        playerSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                stopAll()
                playerTime = (playerAsset?.duration ?: 0f) * value / 1000f
                refreshPlayer()
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        recorderSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) seek(project.length() * value / 1000f)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    private fun setupSearch() {
        fun watch(id: Int, onChange: () -> Unit) {
            view<EditText>(id).addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable) {
                    onChange()
                }
            })
        }
        watch(R.id.binSearch) { showBin(binTab) }
        watch(R.id.effectSearch) { showEffects() }
    }

    /** Picks the chroma key colour or the object to follow. Moving pictures is in Screen.kt. */
    private fun setupRecorderTouch() {
        recorder.onTouchFrame = touch@{ x, y, action ->
            if (trackingClipId >= 0) {
                if (action == MotionEvent.ACTION_UP) {
                    val id = trackingClipId
                    trackingClipId = -1
                    view<TextView>(R.id.recorderTitle).text = "RECORDER"
                    trackFrom(id, x, y)
                }
                return@touch
            }
            if (pickingClipId >= 0 && action == MotionEvent.ACTION_UP) pickColour(x, y)
        }
    }

    internal fun startTracking() {
        val clip = selectedVideoClip() ?: return
        if (project.asset(clip.assetId)?.type != VIDEO || clip.frozen) {
            toast("Select a video clip to track")
            return
        }
        showClip(clip, 0f)
        trackingClipId = clip.id
        view<TextView>(R.id.recorderTitle).text = "RECORDER  •  TAP THE OBJECT TO FOLLOW"
    }

    // ---------- subtitles, camera and generated clips ----------

    private fun pickSubtitles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "*/*"
        try {
            startActivityForResult(intent, 4)
        } catch (e: Exception) {
            toast("No file picker found")
        }
    }

    private fun importSubtitles(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        } catch (e: Exception) {
            ""
        }
        val list = parseSrt(text)
        if (list.isEmpty()) {
            message("Subtitles", "No subtitles found. Choose an .srt file.")
            return
        }
        stopAll()
        val before = project.state()
        val track = project.addSubtitles(list)
        if (track < 0) {
            message("Subtitles", "No video track has room for all of them. Free one track (V4 is best).")
            return
        }
        project.remember(before)
        changed()
        toast("${list.size} subtitles added to " + TRACK_NAMES[track])
    }

    private fun captureVideo() {
        // the app declares CAMERA, so Android wants it granted before the camera app may be opened
        withPermission(android.Manifest.permission.CAMERA) {
            try {
                startActivityForResult(Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE), 3)
            } catch (e: Exception) {
                toast("No camera app found")
            }
        }
    }

    /** Copies the camera's recording into the app, so it stays available. */
    private fun keepCapture(uri: Uri) {
        toast("Saving the recording…")
        Thread(Runnable {
            val folder = java.io.File(filesDir, "studio/capture")
            folder.mkdirs()
            val file = java.io.File(folder, "Capture_" + stamp() + ".mp4")
            val ok = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    java.io.FileOutputStream(file).use { input.copyTo(it) }
                }
                file.length() > 0
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                if (ok) importFile(Uri.fromFile(file), file.name) else toast("Could not read the recording")
            }
        }).start()
    }

    private fun newGenerated(name: String, scene: Int) {
        val asset = project.addAsset(name, PHOTO, StudioPrefs.still(this), scene)
        showBin(PHOTO)
        select(asset)
        toast("Added to the Photo bin")
    }

    private fun newMatte() {
        val names = arrayOf("Black", "White", "Red", "Green", "Blue", "Yellow", "Gold", "Grey")
        val colors = intArrayOf(0xFF000000.toInt(), -1, 0xFFC62828.toInt(), 0xFF00C000.toInt(), 0xFF1E4FD8.toInt(),
            0xFFFFE030.toInt(), 0xFFE5B94E.toInt(), 0xFF808080.toInt())
        AlertDialog.Builder(this)
            .setTitle("Colour matte")
            .setItems(names) { _: DialogInterface, which: Int -> newGenerated("Matte_" + names[which], colors[which]) }
            .show()
    }

    // ---------- playback ----------

    /** The Player shows the source file as a one-clip timeline. */
    private fun playerScene(): Scene? {
        val asset = playerAsset ?: return null
        val track = if (asset.type == AUDIO) A1 else V1
        val clip = Clip(-asset.id - 10, asset.id, track, 0f, asset.duration)
        // a nested sequence plays its own timeline in the Player
        val nested = if (asset.isNested()) project.sequenceScenes(asset.sequence) else emptyMap()
        return Scene(listOf(clip), mapOf(asset.id to asset), FloatArray(AUDIO_TRACKS) { 1f }, BooleanArray(AUDIO_TRACKS),
            aspect = project.aspect, proxy = project.useProxy, nested = nested)
    }

    private fun startPlayback(scene: Scene, from: Float) {
        playStartedAt = SystemClock.uptimeMillis() - (from * 1000).toLong()
        audio.start(scene, from)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun togglePlayer() {
        val asset = playerAsset ?: return
        val wasPlaying = playerPlaying
        stopAll()
        if (!wasPlaying) {
            if (playerTime >= asset.duration - 0.05f) playerTime = 0f
            val scene = playerScene() ?: return
            playerPlaying = true
            startPlayback(scene, playerTime)
        }
        refreshPlayer()
    }

    private fun toggleRecorder() {
        val wasPlaying = recorderPlaying
        stopAll()
        if (!wasPlaying && project.length() > 0f) {
            if (timeline.playhead >= project.length() - 0.05f) timeline.playhead = 0f
            recorderPlaying = true
            startPlayback(project.scene(), timeline.playhead)
        }
        refreshRecorder()
    }

    private fun playRange() {
        val from = if (project.inPoint >= 0f) project.inPoint else 0f
        if (project.outPoint < 0f && project.inPoint < 0f) {
            toast("Set an In or Out point first")
            return
        }
        stopAll()
        timeline.playhead = from
        toggleRecorder()
        playEnd = project.outPoint
    }

    internal fun stopAll() {
        playerPlaying = false
        recorderPlaying = false
        playEnd = -1f
        handler.removeCallbacks(ticker)
        audio.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view<TextView>(R.id.playerPlay).text = "▶"
        view<TextView>(R.id.recPlay).text = "▶"
        view<TextView>(R.id.barPlay).text = "▶"
        view<MeterView>(R.id.meter).set(0f, 0f)
    }

    internal fun seek(time: Float) {
        stopAll()
        timeline.playhead = Math.max(0f, Math.min(time, project.length()))
        timeline.keepPlayheadVisible()
        refreshRecorder()
    }

    internal fun refreshPlayer() {
        val length = playerAsset?.duration ?: 0f
        playerSeek.progress = if (length > 0f) (playerTime / length * 1000).toInt() else 0
        view<TextView>(R.id.playerPlay).text = if (playerPlaying) "❚❚" else "▶"
        // the last frame of a clip is just before its end
        player.show(playerScene(), Math.max(0f, Math.min(playerTime, length - 0.02f)))
    }

    internal fun refreshRecorder() {
        val length = project.length()
        val scene = project.scene()
        val shown = if (timeline.playhead >= length - 0.001f) Math.max(0f, length - 0.02f) else timeline.playhead
        recorder.show(scene, shown)
        if (recorderPlaying) audio.update(scene)
        recorderSeek.progress = if (length > 0f) (timeline.playhead / length * 1000).toInt() else 0
        val icon = if (recorderPlaying) "❚❚" else "▶"
        view<TextView>(R.id.recPlay).text = icon
        view<TextView>(R.id.barPlay).text = icon
        view<TextView>(R.id.timecode).text = timecode(timeline.playhead) + " / " + timecode(length)
        timeline.invalidate()
        if (!recorderPlaying) updateStatus()
    }

    // ---------- status and modes ----------

    private fun onOff(value: Boolean) = if (value) "On" else "Off"

    internal fun updateStatus() {
        val free = try {
            String.format(java.util.Locale.US, "%.1fGB free", filesDir.usableSpace / 1073741824.0)
        } catch (e: Exception) {
            ""
        }
        val size = frameSize(project.aspect, 1080)
        view<TextView>(R.id.statusBar).text = "Ready  |  Project " + size[0] + "x" + size[1] + " 30fps  |  " +
                (if (project.useProxy) "PROXY  |  " else "") + free +
                "  |  Snap: " + onOff(timeline.snapping) + "  |  Ripple: " + onOff(timeline.ripple) +
                "  |  Scale: " + timeline.scalePercent() + "%"
        showSequenceName()
    }

    private fun updateModeButtons() {
        view<View>(R.id.tbSnap).isSelected = timeline.snapping
        view<View>(R.id.tbRipple).isSelected = timeline.ripple
        updateStatus()
    }

    private fun toggleSnap() = applyModes(!timeline.snapping, timeline.ripple)

    private fun toggleRipple() = applyModes(timeline.snapping, !timeline.ripple)

    /** Snap and Ripple, kept for the next time (User Settings › Timeline). */
    internal fun applyModes(snap: Boolean, ripple: Boolean) {
        timeline.snapping = snap
        timeline.ripple = ripple
        StudioPrefs.set(this, "snap", snap)
        StudioPrefs.set(this, "ripple", ripple)
        updateModeButtons()
    }

    internal fun applyPreviewPrefs() {
        recorder.safeArea = StudioPrefs.safeArea(this)
        recorder.showTimecode = StudioPrefs.timecode(this)
        player.showTimecode = recorder.showTimecode
        recorder.invalidate()
        player.invalidate()
    }

    private val autosaveTick = object : Runnable {
        override fun run() {
            val minutes = StudioPrefs.autosaveMinutes(this@StudioActivity)
            if (minutes <= 0) return
            if (autosaveReady && exporter == null && !recorderPlaying) try {
                ProjectStore.save(this@StudioActivity, AUTOSAVE, project)
            } catch (e: Exception) {
                android.util.Log.e("ClipVerse", "autosave failed", e)
            }
            handler.postDelayed(this, minutes * 60000L)
        }
    }

    /** User Settings › Project File: saves every few minutes while the editor is open. */
    internal fun startAutosave() {
        handler.removeCallbacks(autosaveTick)
        val minutes = StudioPrefs.autosaveMinutes(this)
        if (minutes > 0) handler.postDelayed(autosaveTick, minutes * 60000L)
    }

    private fun toggleToolbar() {
        val bar = view<View>(R.id.toolbar)
        val show = bar.visibility != View.VISIBLE
        toolbarHidden = !show
        bar.visibility = if (show) View.VISIBLE else View.GONE
        view<View>(R.id.statusBar).visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun toggleSafeArea() {
        StudioPrefs.set(this, "safe", !recorder.safeArea)
        applyPreviewPrefs()
    }

    private fun toggleMarker() {
        project.remember()
        val added = project.toggleMarker(timeline.playhead)
        changed()
        toast(if (added) "Marker added" else "Marker removed")
    }

    private fun setRange(isIn: Boolean) {
        if (isIn) {
            project.inPoint = timeline.playhead
            if (project.outPoint >= 0f && project.outPoint <= project.inPoint) project.outPoint = -1f
        } else {
            project.outPoint = timeline.playhead
            if (project.inPoint >= project.outPoint) project.inPoint = -1f
        }
        changed()
    }

    // ---------- asset bin ----------

    private fun setSourcePoint(isIn: Boolean) {
        val asset = playerAsset ?: return
        if (isIn) {
            playerInPoint = playerTime
            if (playerOutPoint >= 0f && playerOutPoint <= playerInPoint) playerOutPoint = -1f
        } else {
            playerOutPoint = playerTime
            if (playerInPoint >= playerOutPoint) playerInPoint = -1f
        }
        showPlayerTitle(asset)
    }

    private fun showPlayerTitle(asset: Asset) {
        var title = "PLAYER  •  " + asset.name
        if (playerInPoint >= 0f || playerOutPoint >= 0f) {
            val a = if (playerInPoint >= 0f) playerInPoint else 0f
            val b = if (playerOutPoint >= 0f) playerOutPoint else asset.duration
            title = String.format(java.util.Locale.US, "PLAYER  [%.1f–%.1fs]  %s", a, b, asset.name)
        }
        view<TextView>(R.id.playerTitle).text = title
    }

    internal fun select(asset: Asset) {
        if (playerPlaying) stopAll()
        if (playerAsset !== asset) {
            playerInPoint = -1f
            playerOutPoint = -1f
        }
        playerAsset = asset
        playerTime = 0f
        showPlayerTitle(asset)
        refreshPlayer()
        highlightBin()
    }

    internal fun refreshBin() = showBin(binTab)

    internal fun showBin(type: Int) {
        binTab = type
        view<View>(R.id.tabVideo).isSelected = type == VIDEO
        view<View>(R.id.tabPhoto).isSelected = type == PHOTO
        view<View>(R.id.tabAudio).isSelected = type == AUDIO
        val list = view<LinearLayout>(R.id.assetList)
        list.removeAllViews()
        val search = view<EditText>(R.id.binSearch).text.toString().trim()
        for (asset in project.assets) {
            if (asset.type == type && (search.isEmpty() || asset.name.contains(search, true))) list.addView(assetRow(asset))
        }
        highlightBin()
    }

    private fun assetRow(asset: Asset): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setPadding(dp(3), dp(2), dp(3), dp(2))
        row.tag = asset.id

        val thumb = ImageView(this)
        var picture = thumbs[asset.id]
        if (picture == null) {
            picture = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
            val scene = if (asset.type == AUDIO) 7 else if (asset.uri == null) asset.scene else 6
            Art.draw(Canvas(picture), RectF(0f, 0f, 160f, 90f), scene, 1f)
        }
        thumb.setImageBitmap(picture)
        row.addView(thumb, LinearLayout.LayoutParams(dp(44), dp(26)))

        val label = TextView(this)
        label.text = asset.name + "\n" + timecode(asset.duration)
        label.setTextColor(0xFFE4E4E6.toInt())
        label.textSize = 8f
        label.maxLines = 2
        label.setPadding(dp(4), 0, 0, 0)
        row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        row.setOnClickListener {
            select(asset)
            showScreen(true)
        }
        row.setOnLongClickListener { v ->
            select(asset)
            showScreen(false)
            v.startDrag(ClipData.newPlainText("asset", asset.name), View.DragShadowBuilder(v), asset.id, 0)
            true
        }
        return row
    }

    private fun highlightBin() {
        val list = view<LinearLayout>(R.id.assetList)
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            row.setBackgroundColor(if (row.tag == playerAsset?.id) 0xFF4A4230.toInt() else 0)
        }
    }

    // ---------- editing ----------

    internal fun changed() {
        hideClipBar()
        // a linked picture and sound stay together, whatever was changed
        project.followLinks(timeline.selectedId)
        if (timeline.playhead > project.length()) timeline.playhead = project.length()
        if (project.clip(timeline.selectedId) == null) timeline.selectedId = -1
        refreshRecorder()
    }

    /** 0 = add in the next free place, 1 = insert at playhead, 2 = overwrite at playhead */
    private fun addSelected(mode: Int) {
        val asset = playerAsset ?: return
        if (!nestAllowed(asset)) return
        val track = if (asset.type == AUDIO) A1 else V1
        if (project.locked[track]) {
            toast(TRACK_NAMES[track] + " is locked")
            return
        }
        val from = if (playerInPoint >= 0f) playerInPoint else 0f
        val to = if (playerOutPoint >= 0f) playerOutPoint else asset.duration
        val length = Math.max(MIN_CLIP, to - from)
        stopAll()
        project.remember()
        val clip = when (mode) {
            1 -> project.insert(asset, track, timeline.playhead, from, length)
            2 -> project.overwrite(asset, track, timeline.playhead, from, length)
            else -> project.add(asset, track, timeline.playhead, from, length)
        }
        soundBelow(clip)
        timeline.selectedId = clip.id
        timeline.playhead = clip.start
        timeline.keepPlayheadVisible()
        showScreen(false)
        changed()
        toast("Added to " + TRACK_NAMES[clip.track])
    }

    /**
     * User Settings › Timeline: a video's sound goes to its own A track, linked to the picture.
     * Shows where it went, or why it stayed in the video.
     */
    internal fun soundBelow(clip: Clip) {
        val asset = project.asset(clip.assetId) ?: return
        if (asset.type != VIDEO || !asset.hasAudio || !isVideoTrack(clip.track) || !StudioPrefs.linkSound(this)) return
        val sound = project.soundBelow(clip)
        if (sound == null) toast("No free audio track here: the sound stays in the video")
        else timeline.showTrack(sound.track)
    }

    internal fun selectedClip(): Clip? {
        val clip = project.clip(timeline.selectedId)
        if (clip == null) {
            toast("Select a clip on the timeline first")
            return null
        }
        if (project.locked[clip.track]) {
            toast(TRACK_NAMES[clip.track] + " is locked")
            return null
        }
        return clip
    }

    internal fun selectedVideoClip(): Clip? {
        val clip = selectedClip() ?: return null
        if (!isVideoTrack(clip.track)) {
            toast("Select a video clip on the timeline first")
            return null
        }
        return clip
    }

    internal fun clipAction(index: Int) {
        when (index) {
            0 -> addSelected(0)
            1 -> addSelected(1)
            2 -> addSelected(2)
            3 -> replaceSelected()
            4 -> split()
            5 -> delete()
            6 -> separateAudio()
            7 -> freezeFrame()
            8 -> layouterDialog()
            9 -> adjustDialog()
            10 -> chromaDialog()
            11 -> clipAudioDialog()
            12 -> audioFilterDialog()
            13 -> speedDialog()
            14 -> editSelectedTitle()
            15 -> removeEffects()
            16 -> keyframeDialog()
            17 -> maskDialog()
            18 -> startTracking()
            19 -> stabilizeClip()
            20 -> trimDialog()
            21 -> closeGaps()
            22 -> multicam()
            23 -> setBig(true)
            24 -> openGallery(true)
            25 -> unlinkSelected()
            26 -> linkSelected()
            27 -> colorMatte()
            28 -> createStill()
            30 -> selectedClip()?.let { c -> startPicking(c) }
            31 -> ungroupSelected()
            32 -> clipColorDialog()
            33 -> renameClip()
            34 -> clipProperties()
            35 -> sceneDetection()
            36 -> addAdjustmentClip()
            37 -> loudnessMeter()
            38 -> openNestedOfSelected()
            39 -> nestSelected()
            else -> toggleMix()
        }
    }

    internal fun split() {
        val t = timeline.playhead
        val under = { c: Clip -> t > c.start + 0.1f && t < c.end - 0.1f && !project.locked[c.track] }
        val selected = project.clip(timeline.selectedId)
        val clip = if (selected != null && under(selected)) selected
        else project.clips.sortedBy { it.track }.firstOrNull { under(it) }
        if (clip == null) {
            toast("Move the playhead inside a clip to split it")
            return
        }
        stopAll()
        project.remember()
        val second = project.split(clip, t) ?: return
        timeline.selectedId = second.id
        changed()
    }

    internal fun delete(ripple: Boolean = timeline.ripple, whole: Boolean = true) {
        val clip = selectedClip() ?: return
        stopAll()
        project.remember()
        project.delete(clip, ripple, whole)
        timeline.selectedId = -1
        changed()
    }

    private fun copy() {
        val clip = selectedClip() ?: return
        project.clipboard = clip.copy()
        toast("Copied")
    }

    private fun cut() {
        val clip = selectedClip() ?: return
        project.clipboard = clip.copy(group = 0)
        delete(whole = false)
        toast("Cut — Paste places it at the playhead")
    }

    private fun paste() {
        val source = project.clipboard
        if (source == null || (source.assetId != -1 && project.asset(source.assetId) == null)) {
            toast("Nothing to paste")
            return
        }
        if (project.locked[source.track]) {
            toast(TRACK_NAMES[source.track] + " is locked")
            return
        }
        project.asset(source.assetId)?.let { if (!nestAllowed(it)) return }
        stopAll()
        project.remember()
        val start = project.freeStart(source.track, timeline.playhead, source.duration)
        val clip = source.copy(id = project.newClipId(), start = start, link = 0, group = 0)
        project.clips.add(clip)
        timeline.selectedId = clip.id
        changed()
    }

    private fun replaceSelected() {
        val clip = selectedClip() ?: return
        val asset = playerAsset ?: return
        if (!nestAllowed(asset)) return
        stopAll()
        val before = project.state()
        if (!project.replace(clip, asset)) {
            toast("Choose the same kind of media in the bin first")
            return
        }
        project.remember(before)
        changed()
    }

    private fun separateAudio() {
        val clip = selectedClip() ?: return
        stopAll()
        val before = project.state()
        val sound = project.soundBelow(clip)
        if (sound == null) {
            toast("Needs a video clip with sound and a free audio track")
            return
        }
        project.remember(before)
        timeline.selectedId = sound.id
        changed()
        toast("Sound moved to " + TRACK_NAMES[sound.track])
    }

    internal fun freezeFrame() {
        val clip = selectedVideoClip() ?: return
        stopAll()
        val before = project.state()
        val still = project.freeze(clip, timeline.playhead, 2f)
        if (still == null) {
            toast("Put the playhead on a video clip first")
            return
        }
        project.remember(before)
        timeline.selectedId = still.id
        changed()
        toast("Freeze frame added (2s)")
    }

    private fun removeEffects() {
        val clip = selectedClip() ?: return
        stopAll()
        project.remember()
        if (clip.speed != 1f) project.setSpeed(clip, 1f)
        project.clips[project.clips.indexOfFirst { it.id == clip.id }] = clip.cleared()
        changed()
    }

    private fun undo() {
        stopAll()
        if (!project.undo()) toast("Nothing to undo")
        changed()
    }

    private fun redo() {
        stopAll()
        if (!project.redo()) toast("Nothing to redo")
        changed()
    }

    // ---------- import ----------

    internal fun openPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "*/*"
        intent.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*", "audio/*"))
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(intent, 1)
        } catch (e: Exception) {
            toast("No file picker found")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FONT) {
            fontResult(resultCode, data)
            return
        }
        if (requestCode == PICK_VFX) {
            vfxResult(resultCode, data)
            return
        }
        if (requestCode == PICK_EXTRACT || requestCode == PICK_EXTRACT_SYSTEM) {
            extractResult(requestCode, resultCode, data)
            return
        }
        if (requestCode == PICK_GALLERY || requestCode == PICK_LAYER) {
            galleryResult(requestCode == PICK_LAYER, resultCode, data)
            return
        }
        if (resultCode != RESULT_OK || data == null) return
        val single = data.data
        if (requestCode == 3 && single != null) keepCapture(single)
        if (requestCode == 4 && single != null) importSubtitles(single)
        if (requestCode == PICK_LUT && single != null) importLut(single)
        if (requestCode == PICK_GIF && single != null) addGif(single, "GIF")
        if (requestCode != 1) return
        val uris = ArrayList<Uri>()
        val many = data.clipData
        if (many != null) {
            for (i in 0 until many.itemCount) uris.add(many.getItemAt(i).uri)
        } else {
            val one = data.data
            if (one != null) uris.add(one)
        }
        for (uri in uris) {
            try {
                // keep access, so saved projects can open the file again
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // some pickers do not allow it
            }
            importFile(uri)
        }
    }

    internal fun importFile(uri: Uri, fileName: String? = null, kind: Int? = null, then: ((Asset?) -> Unit)? = null) {
        val mime = contentResolver.getType(uri) ?: android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension((uri.lastPathSegment ?: "").substringAfterLast('.', "").lowercase()) ?: ""
        // an imported GIF stays animated
        if (mime == "image/gif") {
            addGif(uri, fileName ?: "GIF")
            then?.invoke(null)
            return
        }
        val type = kind ?: if (mime.startsWith("audio")) AUDIO else if (mime.startsWith("image")) PHOTO else VIDEO
        var name = fileName ?: "Imported"
        try {
            val cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null) {
                if (cursor.moveToFirst()) name = cursor.getString(0) ?: name
                cursor.close()
            }
        } catch (e: Exception) {
            // keep the default name
        }
        toast("Importing $name…")
        Thread(Runnable {
            val still = StudioPrefs.still(this)
            var duration = if (type == PHOTO) still else 0f
            var thumb: Bitmap? = null
            var hasAudio = type == AUDIO
            try {
                if (type != PHOTO) {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(applicationContext, uri)
                        val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        if (ms != null) duration = ms.toLong() / 1000f
                    } finally {
                        reader.release()
                    }
                    if (type == VIDEO) hasAudio = hasAudioTrack(uri)
                }
                thumb = makeThumb(type, uri.toString())
            } catch (e: Exception) {
                duration = if (type == PHOTO) still else 0f
            }
            runOnUiThread {
                if (duration <= 0f) {
                    toast("Could not read $name")
                    then?.invoke(null)
                } else {
                    val asset = project.addAsset(name, type, Math.max(MIN_CLIP, duration), if (type == AUDIO) 7 else 6)
                    asset.uri = uri.toString()
                    asset.hasAudio = hasAudio
                    val picture = thumb
                    if (picture != null) thumbs[asset.id] = picture
                    prepareAudio(asset)
                    showBin(type)
                    select(asset)
                    then?.invoke(asset)
                }
            }
        }).start()
    }

    /** Small picture for the bin; call from a background thread. */
    internal fun makeThumb(type: Int, uri: String): Bitmap? {
        var full: Bitmap? = null
        if (type == PHOTO) full = loadPhoto(applicationContext, uri, 320)
        else if (type == VIDEO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(applicationContext, Uri.parse(uri))
                full = reader.getFrameAtTime(0)
            } catch (e: Exception) {
                full = null
            } finally {
                reader.release()
            }
        }
        val picture = full ?: return null
        val w = Math.min(160, picture.width)
        return Bitmap.createScaledBitmap(picture, w, Math.max(1, picture.height * w / picture.width), true)
    }

    private fun hasAudioTrack(uri: Uri): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(this, uri, null)
            (0 until extractor.trackCount).any {
                (extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")
            }
        } catch (e: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        val action = pendingAction
        pendingAction = null
        if (requestCode != 2 || action == null) return
        if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) action()
        else toast("Permission is needed for this")
    }

    // ---------- timeline callbacks ----------

    override fun onSeek(time: Float) {
        stopAll()
        timeline.playhead = time
        showScreen(false)
        refreshRecorder()
    }

    override fun onSelect(clipId: Int) {
        stopAll()
        showScreen(false)
        recorder.invalidate()
        val clip = project.clip(clipId) ?: return
        val asset = project.asset(clip.assetId) ?: return
        select(asset)
        playerTime = Math.min(clip.offset, asset.duration)
        refreshPlayer()
    }

    override fun onChanged() {
        changed()
    }

    override fun onTapClip(clipId: Int) {
        showClipBar(clipId)
    }

    override fun onTouchStart() {
        hideClipBar()
    }

    override fun onDropAsset(assetId: Int, track: Int, time: Float) {
        val asset = project.asset(assetId) ?: return
        if (!nestAllowed(asset)) return
        val target = project.trackFor(asset, track)
        if (project.locked[target]) {
            toast(TRACK_NAMES[target] + " is locked")
            return
        }
        stopAll()
        project.remember()
        // ripple mode inserts and pushes the rest, otherwise the next free place is used
        val clip = if (timeline.ripple) project.insert(asset, track, time) else project.add(asset, track, time)
        soundBelow(clip)
        timeline.selectedId = clip.id
        changed()
    }

    override fun onDropTransition(name: String, track: Int, time: Float) {
        // the clip whose start is closest to where it was dropped, preferring a real join
        val scene = project.scene()
        val videos = project.clips.filter { it.track == Math.min(V1, track) && !project.locked[it.track] }
        val joins = videos.filter { scene.previous(it) != null }
        val pool = if (joins.isNotEmpty()) joins else videos
        val clip = pool.sortedBy { Math.abs(it.start - time) }.firstOrNull()
        if (clip == null) {
            toast("Drop it on a video track between two clips")
            return
        }
        timeline.selectedId = clip.id
        applyTransition(clip, name)
    }

    override fun onTrackButton(track: Int, what: Int) {
        if (what == 0) {
            project.locked[track] = !project.locked[track]
            toast(TRACK_NAMES[track] + if (project.locked[track]) " locked" else " unlocked")
        } else {
            project.remember()
            if (isVideoTrack(track)) project.hidden[track] = !project.hidden[track]
            else project.trackMuted[track - A1] = !project.trackMuted[track - A1]
        }
        changed()
    }

    internal fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    internal fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    internal fun message(title: String, text: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }
}
