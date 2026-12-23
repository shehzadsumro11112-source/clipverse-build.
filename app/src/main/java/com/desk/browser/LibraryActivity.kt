package com.desk.browser

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** One screen for History, Bookmarks and Downloads (with live download progress). */
class LibraryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_URL = "url"
        const val EXTRA_NEW_TAB = "new_tab"
        const val MODE_HISTORY = "history"
        const val MODE_BOOKMARKS = "bookmarks"
        const val MODE_DOWNLOADS = "downloads"
        const val MODE_OFFLINE = "offline"
        /** id of a page saved for offline reading (the browser shows it in reading mode) */
        const val EXTRA_OFFLINE = "offline_id"
    }

    class Row(
        val title: String,
        val url: String,
        val time: Long,
        val dlId: Long = 0L,
        var sub: String = "",
        var progress: Int = -1,  // -1 none, -2 indeterminate, 0..99 percent
        val jobId: Long = 0L     // a video being saved by the browser (see VideoJobs)
    )

    private var jobsShown = -1
    private var query = ""

    private lateinit var mode: String
    private lateinit var listView: ListView
    private val rows = mutableListOf<Row>()
    private val handler = Handler(Looper.getMainLooper())
    private val fmt: DateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    private val dm by lazy { getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }

    private val ticker = object : Runnable {
        override fun run() {
            refreshDownloads()
            handler.postDelayed(this, 1000)
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_entry, parent, false)
            val r = rows[position]
            v.findViewById<TextView>(R.id.tvTitle).text = r.title.ifBlank { r.url }
            v.findViewById<TextView>(R.id.tvSub).text = r.sub
            val pb = v.findViewById<ProgressBar>(R.id.pbItem)
            when {
                r.progress in 0..99 -> {
                    pb.visibility = View.VISIBLE
                    pb.isIndeterminate = false
                    pb.progress = r.progress
                }
                r.progress == -2 -> {
                    pb.visibility = View.VISIBLE
                    pb.isIndeterminate = true
                }
                else -> pb.visibility = View.GONE
            }
            return v
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_library)

        val root = findViewById<LinearLayout>(R.id.libRoot)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_HISTORY
        findViewById<TextView>(R.id.tvLibTitle).text = when (mode) {
            MODE_BOOKMARKS -> "Bookmarks"
            MODE_DOWNLOADS -> "Downloads"
            MODE_OFFLINE -> "Offline pages"
            else -> "History"
        }
        findViewById<ImageButton>(R.id.btnLibBack).setOnClickListener { finish() }
        val btnFolder = findViewById<Button>(R.id.btnFolder)
        btnFolder.isVisible = mode == MODE_DOWNLOADS
        btnFolder.setOnClickListener {
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            } catch (e: Exception) {
                toast("No Downloads app found")
            }
        }
        findViewById<Button>(R.id.btnLibClear).setOnClickListener { confirmClearAll() }

        val etSearch = findViewById<android.widget.EditText>(R.id.etLibSearch)
        etSearch.isVisible = mode != MODE_DOWNLOADS
        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                query = s?.toString()?.trim().orEmpty()
                load()
            }
        })

        listView = findViewById(R.id.list)
        listView.adapter = adapter
        listView.emptyView = findViewById(R.id.tvEmpty)
        listView.setOnItemClickListener { _, _, pos, _ -> rows.getOrNull(pos)?.let { onRowClick(it) } }
        listView.setOnItemLongClickListener { _, view, pos, _ ->
            rows.getOrNull(pos)?.let { onRowLongClick(it, view) }
            true
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (mode == MODE_DOWNLOADS) handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun load() {
        rows.clear()
        jobsShown = -1
        when (mode) {
            MODE_HISTORY -> Store.history().forEach {
                rows.add(Row(it.title, it.url, it.time, sub = host(it.url) + "  ·  " + fmt.format(Date(it.time))))
            }
            MODE_BOOKMARKS -> Store.bookmarks().forEach {
                val f = Store.folderOf(it.url)
                rows.add(Row(it.title, it.url, it.time, sub = if (f.isEmpty()) it.url else "📁 $f  ·  " + it.url))
            }
            MODE_DOWNLOADS -> Store.downloads().forEach {
                rows.add(Row(it.title, it.url, it.time, dlId = it.id))
            }
            MODE_OFFLINE -> OfflinePages.list(this).forEach {
                rows.add(Row(it.title.ifBlank { it.url }, it.url, it.time, dlId = it.id,
                    sub = "Saved " + fmt.format(Date(it.time)) + "  ·  reads without internet"))
            }
        }
        if (query.isNotEmpty() && mode != MODE_DOWNLOADS) {
            rows.removeAll { !it.title.contains(query, true) && !it.url.contains(query, true) && !it.sub.contains(query, true) }
        }
        if (mode == MODE_DOWNLOADS) refreshDownloads() else adapter.notifyDataSetChanged()
    }

    private fun jobText(j: VideoJob): String = when (j.state) {
        VideoJob.QUEUED -> "Waiting…"
        VideoJob.PAUSED -> "Paused  ·  ${j.pct}%  ·  ${size(j.bytes)}  ·  tap to resume"
        VideoJob.MAKING -> "Making the MP4 file…"
        VideoJob.FAILED -> "Stopped: ${j.error}  ·  tap to resume"
        else -> if (j.bytes == 0L) "Starting…" else "${j.pct}%  ·  ${size(j.bytes)}  ·  ${size(j.speed)}/s  ·  " + when {
            j.left >= 3600 -> "${j.left / 3600} h ${j.left % 3600 / 60} min left"
            j.left >= 60 -> "${j.left / 60} min left"
            else -> "${j.left} s left"
        }
    }

    /** Videos the browser is saving, at the top of the list, with live progress. */
    private fun refreshJobs() {
        val jobs = VideoJobs.list.filter { it.state != VideoJob.DONE && it.state != VideoJob.CANCELLED }
        if (jobs.size != jobsShown) {
            // a download finished or started: read the list again
            val finished = jobsShown > jobs.size
            jobsShown = jobs.size
            rows.removeAll { it.jobId != 0L }
            if (finished) {
                rows.removeAll { it.jobId == 0L }
                Store.downloads().forEach { rows.add(Row(it.title, it.url, it.time, dlId = it.id)) }
            }
            for ((i, j) in jobs.withIndex()) rows.add(i, Row(j.title, j.page, j.id, jobId = j.id))
        }
        for (r in rows) {
            if (r.jobId == 0L) continue
            val j = VideoJobs.find(r.jobId) ?: continue
            r.sub = jobText(j)
            r.progress = when (j.state) {
                VideoJob.MAKING, VideoJob.QUEUED -> -2
                else -> j.pct.coerceIn(0, 99)
            }
        }
    }

    private fun jobMenu(r: Row, anchor: View) {
        val j = VideoJobs.find(r.jobId) ?: return
        val pm = PopupMenu(this, anchor)
        if (j.state == VideoJob.RUNNING || j.state == VideoJob.QUEUED) pm.menu.add(0, 1, 0, "Pause")
        if (j.state == VideoJob.PAUSED || j.state == VideoJob.FAILED) pm.menu.add(0, 2, 0, "Resume")
        pm.menu.add(0, 3, 1, "Cancel and delete")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> HlsService.control(this, HlsService.ACTION_PAUSE, j.id)
                2 -> HlsService.control(this, HlsService.ACTION_RESUME, j.id)
                3 -> HlsService.control(this, HlsService.ACTION_CANCEL, j.id)
            }
            handler.postDelayed({ refreshDownloads() }, 300)
            true
        }
        pm.show()
    }

    private fun refreshDownloads() {
        if (mode != MODE_DOWNLOADS) return
        refreshJobs()
        val status = HashMap<Long, Row>()
        for (r in rows) {
            if (r.jobId != 0L) continue
            r.progress = -1
            r.sub = if (r.dlId < 0) "Saved  ·  " + fmt.format(Date(r.time)) else "Removed"
            if (r.dlId > 0) status[r.dlId] = r
        }
        if (status.isNotEmpty()) {
            try {
                val q = DownloadManager.Query().setFilterById(*status.keys.toLongArray())
                dm.query(q)?.use { c ->
                    val iId = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                    val iSt = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                    val iSo = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val iTot = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    while (c.moveToNext()) {
                        val r = status[c.getLong(iId)] ?: continue
                        val st = c.getInt(iSt)
                        val so = c.getLong(iSo)
                        val tot = c.getLong(iTot)
                        val pct = if (tot > 0) (so * 100 / tot).toInt() else -2
                        when (st) {
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                r.sub = "Complete  ·  ${size(tot)}  ·  ${fmt.format(Date(r.time))}"
                            }
                            DownloadManager.STATUS_FAILED -> r.sub = "Failed"
                            DownloadManager.STATUS_PAUSED -> {
                                r.sub = "Paused (waiting for network)  ·  ${size(so)}"
                                r.progress = pct
                            }
                            DownloadManager.STATUS_PENDING -> {
                                r.sub = "Waiting…"
                                r.progress = -2
                            }
                            else -> {
                                r.progress = pct
                                r.sub = if (tot > 0) "$pct%  ·  ${size(so)} / ${size(tot)}" else "Downloading  ·  ${size(so)}"
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun onRowClick(r: Row) {
        if (r.jobId != 0L) {
            val j = VideoJobs.find(r.jobId) ?: return
            if (j.state == VideoJob.PAUSED || j.state == VideoJob.FAILED) {
                HlsService.control(this, HlsService.ACTION_RESUME, j.id)
                handler.postDelayed({ refreshDownloads() }, 300)
            } else listView.getChildAt(rows.indexOf(r) - listView.firstVisiblePosition)?.let { jobMenu(r, it) }
            return
        }
        if (mode == MODE_OFFLINE) {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_OFFLINE, r.dlId))
            finish()
        } else if (mode == MODE_DOWNLOADS) {
            openDownload(r)
        } else {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, r.url))
            finish()
        }
    }

    private fun askFolder(r: Row) {
        val et = android.widget.EditText(this)
        et.hint = "Folder name (empty = no folder)"
        et.setSingleLine()
        et.setText(Store.folderOf(r.url))
        AlertDialog.Builder(this)
            .setTitle("Move to folder")
            .setView(et)
            .setPositiveButton("Save") { _, _ ->
                Store.setFolder(r.url, et.text.toString().trim())
                load()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun onRowLongClick(r: Row, anchor: View) {
        if (r.jobId != 0L) {
            jobMenu(r, anchor)
            return
        }
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        if (mode == MODE_OFFLINE) {
            m.add(0, 20, 0, "Read offline")
            m.add(0, 10, 1, "Open the live page")
            m.add(0, 21, 2, "Delete")
        } else if (mode == MODE_DOWNLOADS) {
            m.add(0, 1, 0, "Open")
            if (r.dlId > 0) m.add(0, 2, 1, "Copy download link")
            m.add(0, 3, 2, "Remove from list")
            m.add(0, 4, 3, "Delete file")
        } else {
            m.add(0, 10, 0, "Open in new tab")
            m.add(0, 2, 1, "Copy link")
            m.add(0, 5, 2, "Delete")
            if (mode == MODE_BOOKMARKS) m.add(0, 30, 3, "Move to folder…")
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                30 -> askFolder(r)
                1 -> openDownload(r)
                2 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("link", r.url))
                    toast("Link copied")
                }
                3 -> {
                    Store.removeDownload(r.dlId); load()
                }
                4 -> confirmDeleteFile(r)
                5 -> {
                    if (mode == MODE_HISTORY) Store.removeHistory(r.url, r.time) else Store.removeBookmark(r.url)
                    load()
                }
                10 -> {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, r.url).putExtra(EXTRA_NEW_TAB, true))
                    finish()
                }
                20 -> {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_OFFLINE, r.dlId))
                    finish()
                }
                21 -> {
                    OfflinePages.delete(this, r.dlId); load()
                }
            }
            true
        }
        pm.show()
    }

    private fun openDownload(r: Row) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (r.dlId > 0) {
                val uri = dm.getUriForDownloadedFile(r.dlId)
                if (uri == null) {
                    toast("Download not finished yet"); return
                }
                intent.setDataAndType(uri, dm.getMimeTypeForDownloadedFile(r.dlId))
            } else {
                val uri = Uri.parse(r.url)
                intent.setDataAndType(uri, contentResolver.getType(uri))
            }
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("No app can open this file")
        } catch (e: Exception) {
            toast("Open it from the Downloads folder")
        }
    }

    private fun confirmDeleteFile(r: Row) {
        AlertDialog.Builder(this)
            .setTitle("Delete file?")
            .setMessage("\"${r.title}\" will be permanently deleted from your phone.")
            .setPositiveButton("Delete") { _, _ ->
                try {
                    if (r.dlId > 0) dm.remove(r.dlId) else contentResolver.delete(Uri.parse(r.url), null, null)
                } catch (_: Exception) {
                }
                Store.removeDownload(r.dlId)
                load()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmClearAll() {
        val msg = when (mode) {
            MODE_HISTORY -> "Delete all browsing history?"
            MODE_BOOKMARKS -> "Delete all bookmarks?"
            MODE_OFFLINE -> "Delete all offline pages?"
            else -> "Clear the downloads list? (Files stay in your Downloads folder.)"
        }
        AlertDialog.Builder(this)
            .setMessage(msg)
            .setPositiveButton("Clear") { _, _ ->
                when (mode) {
                    MODE_HISTORY -> Store.clearHistory()
                    MODE_BOOKMARKS -> Store.clearBookmarks()
                    MODE_OFFLINE -> OfflinePages.clear(this)
                    else -> Store.clearDownloads()
                }
                load()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun host(url: String): String = try {
        Uri.parse(url).host ?: url
    } catch (e: Exception) {
        url
    }

    private fun size(b: Long): String = when {
        b <= 0 -> "0 B"
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
