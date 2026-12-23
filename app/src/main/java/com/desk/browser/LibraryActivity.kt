package com.desk.browser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** One screen for History, Bookmarks, Downloads (with live progress, pause and resume) and Offline pages. */
@SuppressLint("NotifyDataSetChanged")
class LibraryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_URL = "url"
        const val EXTRA_NEW_TAB = "new_tab"
        const val EXTRA_INCOGNITO = "incognito"
        const val MODE_HISTORY = "history"
        const val MODE_BOOKMARKS = "bookmarks"
        const val MODE_DOWNLOADS = "downloads"
        const val MODE_OFFLINE = "offline"
        /** id of a page saved for offline reading (the browser shows it in reading mode) */
        const val EXTRA_OFFLINE = "offline_id"
    }

    /** a line of the list: a day or section name ([head]), a folder, a page, a file, or a running download */
    private class Row(
        val title: String, val url: String = "", val time: Long = 0L, val id: Long = 0L,
        val head: Boolean = false, val folder: Boolean = false, val job: FileJob? = null, val video: VideoJob? = null
    ) {
        var sub = ""
        /** 0..99 percent, -1 = no bar, -2 = moving bar */
        var progress = -1
    }

    /** what the phone says about a saved file: its size, -1 = the file is not there any more */
    private val sizes = HashMap<Long, Long>()

    private lateinit var mode: String
    private lateinit var listView: RecyclerView
    private lateinit var empty: TextView
    private lateinit var titleView: TextView
    private var rows: List<Row> = emptyList()
    private var query = ""
    /** the bookmark folder that is open, "" = all */
    private var folder = ""
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
    private val dayFmt: DateFormat = DateFormat.getDateInstance(DateFormat.FULL)
    private val dateFmt: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private val dm by lazy { getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    private val accent by lazy { attr(androidx.appcompat.R.attr.colorPrimary) }
    private val dim by lazy { attr(android.R.attr.textColorSecondary) }

    private fun attr(id: Int): Int {
        val v = TypedValue()
        theme.resolveAttribute(id, v, true)
        return if (v.resourceId != 0) androidx.core.content.ContextCompat.getColor(this, v.resourceId) else v.data
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ the list
    private inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val head = v as? TextView
        val box: View? = v.findViewById(R.id.iconBox)
        val icon: ImageView? = v.findViewById(R.id.ivEntry)
        val title: TextView? = v.findViewById(R.id.tvTitle)
        val sub: TextView? = v.findViewById(R.id.tvSub)
        val bar: ProgressBar? = v.findViewById(R.id.pbItem)
        val first: ImageView? = v.findViewById(R.id.btnFirst)
        val second: ImageView? = v.findViewById(R.id.btnSecond)
        var row: Row? = null
    }

    private val adapter = object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position].head) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            if (viewType == 1) return Holder(TextView(this@LibraryActivity).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(dim)
                setPadding(dp(18), dp(16), dp(18), dp(6))
            })
            val h = Holder(layoutInflater.inflate(R.layout.item_entry, parent, false))
            h.box?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor((dim and 0x00FFFFFF) or 0x1F000000)
            }
            h.bar?.progressTintList = ColorStateList.valueOf(accent)
            h.itemView.setOnClickListener { h.row?.let { click(it, h.itemView) } }
            h.itemView.setOnLongClickListener { h.row?.let { more(it, h.second ?: h.itemView) }; true }
            return h
        }

        override fun onBindViewHolder(h: Holder, position: Int) = bind(h, rows[position])
    }

    private fun button(v: ImageView?, icon: Int, name: String, click: () -> Unit) {
        if (v == null) return
        v.isVisible = icon != 0
        if (icon == 0) return
        v.setImageResource(icon)
        v.imageTintList = ColorStateList.valueOf(dim)
        v.contentDescription = name
        v.setOnClickListener { click() }
    }

    private fun bind(h: Holder, r: Row) {
        h.row = r
        h.head?.let {
            it.text = r.title
            return
        }
        h.title?.text = r.title.ifBlank { r.url }
        h.sub?.text = r.sub
        h.sub?.isVisible = r.sub.isNotEmpty()
        h.bar?.isVisible = r.progress != -1
        h.bar?.isIndeterminate = r.progress == -2
        if (r.progress >= 0) h.bar?.progress = r.progress
        val icon = when {
            r.folder -> R.drawable.ic_folder
            r.job != null -> FileNames.icon(r.job.name)
            r.video != null -> R.drawable.ic_movie
            mode == MODE_DOWNLOADS -> FileNames.icon(r.title)
            mode == MODE_OFFLINE -> R.drawable.ic_offline
            else -> R.drawable.ic_public
        }
        h.icon?.setImageResource(icon)
        h.icon?.imageTintList = ColorStateList.valueOf(if (r.folder || mode == MODE_DOWNLOADS) accent else dim)
        if (mode != MODE_DOWNLOADS && !r.folder) {
            fun show(b: Bitmap) {
                if (h.row !== r) return
                h.icon?.imageTintList = null
                h.icon?.setImageBitmap(b)
            }
            Icons.get(this, r.url) { show(it) }?.let { show(it) }
        }
        h.itemView.alpha = if (mode == MODE_DOWNLOADS && sizes[r.id] == -1L) 0.5f else 1f
        val j = r.job
        val v = r.video
        when {
            j != null -> {
                if (j.working && j.again) button(h.first, R.drawable.ic_pause, "Pause") { FileJobs.pause(j.id); reload() }
                else if (!j.working && j.again) button(h.first, R.drawable.ic_play, "Resume") { FileJobs.resume(this, j.id); reload() }
                else button(h.first, 0, "") {}
                button(h.second, R.drawable.ic_close, "Cancel download") { FileJobs.cancel(j.id); reload() }
            }
            v != null -> {
                if (v.state == VideoJob.RUNNING || v.state == VideoJob.QUEUED) button(h.first, R.drawable.ic_pause, "Pause") { video(v, HlsService.ACTION_PAUSE) }
                else if (v.state == VideoJob.PAUSED || v.state == VideoJob.FAILED) button(h.first, R.drawable.ic_play, "Resume") { video(v, HlsService.ACTION_RESUME) }
                else button(h.first, 0, "") {}
                button(h.second, R.drawable.ic_close, "Cancel download") { video(v, HlsService.ACTION_CANCEL) }
            }
            r.folder -> {
                button(h.first, 0, "") {}
                button(h.second, R.drawable.ic_chevron, "Open folder") { click(r, h.itemView) }
            }
            mode == MODE_HISTORY -> {
                button(h.first, 0, "") {}
                button(h.second, R.drawable.ic_close, "Remove ${r.title}") {
                    Store.removeHistory(r.url, r.time)
                    load()
                }
            }
            else -> {
                button(h.first, 0, "") {}
                button(h.second, R.drawable.ic_more_vert, "Options for ${r.title}") { more(r, h.second ?: h.itemView) }
            }
        }
    }

    // ------------------------------------------------------------------ start
    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_library)
        val root = findViewById<LinearLayout>(R.id.libRoot)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_HISTORY
        titleView = findViewById(R.id.tvLibTitle)
        findViewById<ImageButton>(R.id.btnLibBack).setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        val btnFolder = findViewById<Button>(R.id.btnFolder)
        btnFolder.isVisible = mode == MODE_DOWNLOADS
        btnFolder.setOnClickListener {
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            } catch (e: Exception) {
                toast("No Downloads app found")
            }
        }
        findViewById<Button>(R.id.btnLibClear).setOnClickListener { clearAll() }
        findViewById<View>(R.id.searchBox).background = GradientDrawable().apply {
            cornerRadius = dp(23).toFloat()
            setColor((dim and 0x00FFFFFF) or 0x1F000000)
        }
        findViewById<EditText>(R.id.etLibSearch).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                query = s?.toString()?.trim().orEmpty()
                load()
            }
        })
        empty = findViewById(R.id.tvEmpty)
        listView = findViewById(R.id.list)
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter
        listView.itemAnimator = null
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (folder.isNotEmpty()) {
                    folder = ""
                    load()
                } else finish()
            }
        })
        if (mode == MODE_DOWNLOADS) FileJobs.init(this)
        load()
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 500)
        }
    }

    override fun onResume() {
        super.onResume()
        if (mode == MODE_DOWNLOADS) {
            load()
            handler.post(ticker)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    // ------------------------------------------------------------------ what is in the list
    private fun dayName(t: Long): String {
        val c = Calendar.getInstance()
        val today = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        c.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
        c.timeInMillis = t
        return when (c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)) {
            today -> "Today"
            yesterday -> "Yesterday"
            else -> dayFmt.format(Date(t))
        }
    }

    private fun fits(vararg s: String) = query.isEmpty() || s.any { it.contains(query, true) }

    /** puts the name of the day above the first entry of every day */
    private fun byDay(l: List<Row>): List<Row> {
        val out = ArrayList<Row>(l.size + 16)
        var last = ""
        for (r in l) {
            val d = dayName(r.time)
            if (d != last) out.add(Row(d, head = true))
            last = d
            out.add(r)
        }
        return out
    }

    private fun bare(u: String) = u.substringAfter("://").removePrefix("www.").trimEnd('/')

    private fun load() {
        titleView.text = when (mode) {
            MODE_BOOKMARKS -> folder.ifEmpty { "Bookmarks" }
            MODE_DOWNLOADS -> "Downloads"
            MODE_OFFLINE -> "Offline pages"
            else -> "History"
        }
        rows = when (mode) {
            MODE_HISTORY -> byDay(Store.history().filter { fits(it.title, it.url) }.map { e ->
                Row(e.title.ifBlank { bare(e.url) }, e.url, e.time).apply { sub = timeFmt.format(Date(e.time)) + "  ·  " + bare(e.url) }
            })
            MODE_BOOKMARKS -> bookmarks()
            MODE_OFFLINE -> OfflinePages.list(this).filter { fits(it.title, it.url) }.map { e ->
                Row(e.title.ifBlank { bare(e.url) }, e.url, e.time, e.id).apply { sub = dateFmt.format(Date(e.time)) + "  ·  reads without internet" }
            }
            else -> downloads()
        }
        empty.isVisible = rows.isEmpty()
        empty.text = when {
            query.isNotEmpty() -> "Nothing found for \"$query\""
            mode == MODE_HISTORY -> "Pages you visit are shown here"
            mode == MODE_BOOKMARKS -> "No bookmarks yet.\nOpen a page and tap the star in the menu."
            mode == MODE_DOWNLOADS -> "Files you download are shown here"
            else -> "No offline pages yet.\nOpen a page and tap the download arrow at the top of the menu."
        }
        adapter.notifyDataSetChanged()
    }

    private fun bookmarks(): List<Row> {
        val all = Store.bookmarks()
        fun row(e: Store.Entry): Row {
            val f = Store.folderOf(e.url)
            return Row(e.title.ifBlank { bare(e.url) }, e.url, e.time).apply { sub = (if (f.isNotEmpty() && query.isNotEmpty()) "$f  ·  " else "") + bare(e.url) }
        }
        if (query.isNotEmpty()) return all.filter { fits(it.title, it.url, Store.folderOf(it.url)) }.map { row(it) }
        if (folder.isNotEmpty()) return all.filter { Store.folderOf(it.url) == folder }.map { row(it) }
        val folders = all.groupBy { Store.folderOf(it.url) }.filterKeys { it.isNotEmpty() }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        return folders.map { (name, l) -> Row(name, folder = true).apply { sub = if (l.size == 1) "1 bookmark" else "${l.size} bookmarks" } } +
            all.filter { Store.folderOf(it.url).isEmpty() }.map { row(it) }
    }

    // ------------------------------------------------------------------ downloads
    private fun jobs() = FileJobs.list.filter { it.state != FileJob.DONE && it.state != FileJob.CANCELLED }
    private fun videos() = VideoJobs.list.filter { it.state != VideoJob.DONE && it.state != VideoJob.CANCELLED }
    private var shownJobs = ""

    private fun jobsKey() = jobs().joinToString { "${it.id}:${it.state}" } + "|" + videos().joinToString { "${it.id}:${it.state}" } + "|" + Store.downloads().size

    private fun downloads(): List<Row> {
        shownJobs = jobsKey()
        val out = ArrayList<Row>()
        val running = jobs().filter { fits(it.name, it.page) }.map { Row(it.name, it.page, it.id, it.id, job = it) } +
            videos().filter { fits(it.title, it.page) }.map { Row(it.title, it.page, it.id, it.id, video = it) }
        for (r in running) progress(r)
        if (running.isNotEmpty()) {
            out.add(Row("In progress", head = true))
            out.addAll(running)
        }
        val done = Store.downloads().filter { fits(it.title) }.map { e -> Row(e.title, e.url, e.time, e.id).apply { sub = doneText(this) } }
        out.addAll(byDay(done))
        measure(done)
        return out
    }

    private fun doneText(r: Row): String {
        val n = sizes[r.id]
        val ext = FileNames.ext(r.title).uppercase()
        return when (n) {
            -1L -> "Deleted from the phone"
            null -> timeFmt.format(Date(r.time))
            else -> FileJobs.size(n) + "  ·  " + timeFmt.format(Date(r.time)) + if (ext.isNotEmpty()) "  ·  $ext" else ""
        }
    }

    /** asks the phone for the size of every file (off the screen's thread) */
    private fun measure(l: List<Row>) {
        val ask = l.filter { it.id !in sizes }
        if (ask.isEmpty()) return
        Thread {
            val got = ask.associate { it.id to sizeOf(it) }
            handler.post {
                if (isDestroyed) return@post
                sizes.putAll(got)
                for ((i, r) in rows.withIndex()) if (r.id in got) {
                    r.sub = doneText(r)
                    adapter.notifyItemChanged(i)
                }
            }
        }.start()
    }

    private fun sizeOf(r: Row): Long = try {
        if (r.id > 0) dm.query(DownloadManager.Query().setFilterById(r.id))?.use {
            if (it.moveToFirst()) it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)) else -1L
        } ?: -1L
        else if (r.url.startsWith("content://")) contentResolver.query(Uri.parse(r.url), arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        } ?: -1L
        else java.io.File(r.url.removePrefix("file://")).let { if (it.exists()) it.length() else -1L }
    } catch (e: Exception) {
        -1L
    }

    private fun videoText(j: VideoJob): String = when (j.state) {
        VideoJob.QUEUED -> "Waiting…"
        VideoJob.PAUSED -> "Paused  ·  ${j.pct}%  ·  ${FileJobs.size(j.bytes)}"
        VideoJob.MAKING -> "Making the MP4 file…"
        VideoJob.FAILED -> "Stopped: ${j.error}"
        else -> if (j.bytes == 0L) "Starting…" else "${j.pct}%  ·  ${FileJobs.size(j.bytes)}  ·  ${FileJobs.size(j.speed)}/s  ·  " + when {
            j.left >= 3600 -> "${j.left / 3600} h ${j.left % 3600 / 60} min left"
            j.left >= 60 -> "${j.left / 60} min left"
            else -> "${j.left} s left"
        }
    }

    private fun progress(r: Row) {
        r.job?.let {
            r.sub = FileJobs.line(it)
            r.progress = if (it.state == FileJob.FAILED && !it.again) -1 else if (it.pct >= 0) it.pct else if (it.working) -2 else -1
        }
        r.video?.let {
            r.sub = videoText(it)
            r.progress = if (it.state == VideoJob.MAKING || it.state == VideoJob.QUEUED) -2 else it.pct.coerceIn(0, 99)
        }
    }

    private fun tick() {
        if (jobsKey() != shownJobs) {
            load()
            return
        }
        for ((i, r) in rows.withIndex()) {
            if (r.job == null && r.video == null) {
                if (!r.head) break
                continue
            }
            progress(r)
            (listView.findViewHolderForAdapterPosition(i) as? Holder)?.let { bind(it, r) }
        }
    }

    private fun reload() = handler.postDelayed({ if (!isDestroyed) load() }, 60)

    private fun video(j: VideoJob, action: String) {
        HlsService.control(this, action, j.id)
        handler.postDelayed({ if (!isDestroyed) load() }, 300)
    }

    private fun mimeOf(r: Row): String = (if (r.id > 0) dm.getMimeTypeForDownloadedFile(r.id) else null) ?: FileNames.mimeFor(r.title, "")

    private fun uriOf(r: Row): Uri? = if (r.id > 0) dm.getUriForDownloadedFile(r.id) else FileJobs.contentUri(this, r.url)

    private fun openFile(r: Row) {
        val uri = uriOf(r)
        if (uri == null || sizes[r.id] == -1L) {
            toast("This file is not on the phone any more")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(r)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            val ext = FileNames.ext(r.title)
            Snackbar.make(listView, if (ext.isEmpty()) "No app on this phone opens this file" else "No app on this phone opens .$ext files", Snackbar.LENGTH_LONG)
                .setAction("Share") { shareFile(r) }.show()
        } catch (e: Exception) {
            toast("Open it from the Downloads folder")
        }
    }

    private fun shareFile(r: Row) {
        val uri = uriOf(r)
        if (uri == null || sizes[r.id] == -1L) {
            toast("This file is not on the phone any more")
            return
        }
        val i = Intent(Intent.ACTION_SEND).setType(mimeOf(r)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uri)
        startActivity(Intent.createChooser(i, r.title))
    }

    // ------------------------------------------------------------------ taps
    /** opens a page in the browser */
    private fun give(url: String, newTab: Boolean = false, incognito: Boolean = false) {
        if (callingActivity != null) {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, url).putExtra(EXTRA_NEW_TAB, newTab).putExtra(EXTRA_INCOGNITO, incognito))
        } else {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)))
        }
        finish()
    }

    private fun click(r: Row, v: View) {
        when {
            r.folder -> {
                folder = r.title
                load()
            }
            r.job != null -> if (!r.job.working && r.job.again) {
                FileJobs.resume(this, r.job.id)
                reload()
            }
            r.video != null -> if (r.video.state == VideoJob.PAUSED || r.video.state == VideoJob.FAILED) video(r.video, HlsService.ACTION_RESUME)
            mode == MODE_OFFLINE -> {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_OFFLINE, r.id))
                finish()
            }
            mode == MODE_DOWNLOADS -> openFile(r)
            else -> give(r.url)
        }
    }

    private fun more(r: Row, anchor: View) {
        if (r.head || r.folder) return
        val pm = PopupMenu(this, anchor)
        val acts = ArrayList<() -> Unit>()
        fun add(text: String, run: () -> Unit) {
            pm.menu.add(0, acts.size, acts.size, text)
            acts.add(run)
        }
        val page = r.job?.page ?: r.video?.page ?: r.url
        when {
            r.job != null || r.video != null -> {
                if (page.startsWith("http")) add("Open the page it comes from") { give(page, true) }
                r.job?.let { j -> if (j.again) add("Copy download link") { copy(j.url) } }
                add("Cancel download") {
                    r.job?.let { FileJobs.cancel(it.id); reload() }
                    r.video?.let { video(it, HlsService.ACTION_CANCEL) }
                }
            }
            mode == MODE_DOWNLOADS -> {
                add(if (FileNames.ext(r.title) == "apk") "Install" else "Open") { openFile(r) }
                add("Share") { shareFile(r) }
                add("Remove from this list") {
                    Store.removeDownload(r.id)
                    load()
                }
                add("Delete file") { deleteFile(r) }
            }
            mode == MODE_OFFLINE -> {
                add("Read offline") { click(r, anchor) }
                add("Open the live page") { give(r.url, true) }
                add("Delete") {
                    OfflinePages.delete(this, r.id)
                    load()
                }
            }
            else -> {
                add("Open in new tab") { give(r.url, true) }
                add("Open in Incognito tab") { give(r.url, true, true) }
                add("Copy link") { copy(r.url) }
                add("Share") {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.url), "Share link"))
                }
                if (mode == MODE_BOOKMARKS) {
                    add("Edit") { editBookmark(r) }
                    add("Move to folder…") { askFolder(r) }
                    add("Delete") {
                        val f = Store.folderOf(r.url)
                        Store.removeBookmark(r.url)
                        load()
                        Snackbar.make(listView, "Bookmark deleted", Snackbar.LENGTH_LONG).setAction("Undo") {
                            Store.importBookmarks(listOf(Store.Entry(r.title, r.url, r.time)))
                            Store.setFolder(r.url, f)
                            load()
                        }.show()
                    }
                } else {
                    val host = try { Uri.parse(r.url).host?.removePrefix("www.") } catch (e: Exception) { null }
                    if (!host.isNullOrEmpty()) add("More from this site") { findViewById<EditText>(R.id.etLibSearch).setText(host) }
                    add("Remove") {
                        Store.removeHistory(r.url, r.time)
                        load()
                    }
                }
            }
        }
        pm.setOnMenuItemClickListener { item ->
            acts.getOrNull(item.itemId)?.invoke()
            true
        }
        pm.show()
    }

    private fun copy(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("Link copied")
    }

    private fun padded(v: View): View = LinearLayout(this).apply {
        setPadding(dp(22), dp(8), dp(22), 0)
        addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun editBookmark(r: Row) {
        val name = EditText(this).apply { hint = "Name"; setSingleLine(); setText(r.title) }
        val url = EditText(this).apply { hint = "Address"; setSingleLine(); setText(r.url) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(url)
        }
        AlertDialog.Builder(this)
            .setTitle("Edit bookmark")
            .setView(padded(box))
            .setPositiveButton("Save") { _, _ ->
                val u = url.text.toString().trim()
                if (UrlUtil.isAddress(u)) {
                    Store.editBookmark(r.url, name.text.toString().trim().ifEmpty { bare(u) }, UrlUtil.toUrl(u))
                    load()
                } else toast("Type a complete address")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askFolder(r: Row) {
        val names = Store.bookmarks().map { Store.folderOf(it.url) }.filter { it.isNotEmpty() }.distinct().sorted()
        val items = names + (if (Store.folderOf(r.url).isNotEmpty()) listOf("No folder") else emptyList()) + "New folder…"
        AlertDialog.Builder(this)
            .setTitle("Move to folder")
            .setItems(items.toTypedArray()) { _, i ->
                when (items[i]) {
                    "New folder…" -> {
                        val et = EditText(this).apply { hint = "Folder name"; setSingleLine() }
                        AlertDialog.Builder(this).setTitle("New folder").setView(padded(et))
                            .setPositiveButton("Save") { _, _ ->
                                Store.setFolder(r.url, et.text.toString().trim())
                                load()
                            }
                            .setNegativeButton("Cancel", null).show()
                    }
                    "No folder" -> {
                        Store.setFolder(r.url, "")
                        load()
                    }
                    else -> {
                        Store.setFolder(r.url, items[i])
                        load()
                    }
                }
            }
            .show()
    }

    private fun deleteFile(r: Row) {
        AlertDialog.Builder(this)
            .setTitle("Delete file?")
            .setMessage("\"${r.title}\" will be deleted from your phone.")
            .setPositiveButton("Delete") { _, _ ->
                try {
                    if (r.id > 0) dm.remove(r.id)
                    else if (r.url.startsWith("content://")) contentResolver.delete(Uri.parse(r.url), null, null)
                    else java.io.File(r.url.removePrefix("file://")).delete()
                } catch (_: Exception) {
                }
                Store.removeDownload(r.id)
                load()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearAll() {
        if (mode == MODE_HISTORY) {
            val hour = 3600_000L
            val names = arrayOf("Last hour", "Last 24 hours", "Last 7 days", "All time")
            AlertDialog.Builder(this)
                .setTitle("Delete browsing history")
                .setItems(names) { _, i ->
                    if (i == 3) Store.clearHistory() else Store.clearHistorySince(longArrayOf(hour, 24 * hour, 7 * 24 * hour)[i])
                    load()
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        val msg = when (mode) {
            MODE_BOOKMARKS -> "Delete all bookmarks?"
            MODE_OFFLINE -> "Delete all offline pages?"
            else -> "Clear the downloads list? (Files stay in your Downloads folder.)"
        }
        AlertDialog.Builder(this)
            .setMessage(msg)
            .setPositiveButton(if (mode == MODE_DOWNLOADS) "Clear" else "Delete") { _, _ ->
                when (mode) {
                    MODE_BOOKMARKS -> Store.clearBookmarks()
                    MODE_OFFLINE -> OfflinePages.clear(this)
                    else -> Store.clearDownloads()
                }
                folder = ""
                load()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
