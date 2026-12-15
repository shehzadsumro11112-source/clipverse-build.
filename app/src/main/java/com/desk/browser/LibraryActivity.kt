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
    }

    class Row(
        val title: String,
        val url: String,
        val time: Long,
        val dlId: Long = 0L,
        var sub: String = "",
        var progress: Int = -1   // -1 none, -2 indeterminate, 0..99 percent
    )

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
        when (mode) {
            MODE_HISTORY -> Store.history().forEach {
                rows.add(Row(it.title, it.url, it.time, sub = host(it.url) + "  ·  " + fmt.format(Date(it.time))))
            }
            MODE_BOOKMARKS -> Store.bookmarks().forEach {
                rows.add(Row(it.title, it.url, it.time, sub = it.url))
            }
            MODE_DOWNLOADS -> Store.downloads().forEach {
                rows.add(Row(it.title, it.url, it.time, dlId = it.id))
            }
        }
        if (mode == MODE_DOWNLOADS) refreshDownloads() else adapter.notifyDataSetChanged()
    }

    private fun refreshDownloads() {
        if (mode != MODE_DOWNLOADS) return
        val status = HashMap<Long, Row>()
        for (r in rows) {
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
        if (mode == MODE_DOWNLOADS) {
            openDownload(r)
        } else {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, r.url))
            finish()
        }
    }

    private fun onRowLongClick(r: Row, anchor: View) {
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        if (mode == MODE_DOWNLOADS) {
            m.add(0, 1, 0, "Open")
            if (r.dlId > 0) m.add(0, 2, 1, "Copy download link")
            m.add(0, 3, 2, "Remove from list")
            m.add(0, 4, 3, "Delete file")
        } else {
            m.add(0, 10, 0, "Open in new tab")
            m.add(0, 2, 1, "Copy link")
            m.add(0, 5, 2, "Delete")
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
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
            else -> "Clear the downloads list? (Files stay in your Downloads folder.)"
        }
        AlertDialog.Builder(this)
            .setMessage(msg)
            .setPositiveButton("Clear") { _, _ ->
                when (mode) {
                    MODE_HISTORY -> Store.clearHistory()
                    MODE_BOOKMARKS -> Store.clearBookmarks()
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
