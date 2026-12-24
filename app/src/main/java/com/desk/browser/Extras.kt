package com.desk.browser

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.PixelCopy
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saved passwords, bookmark file import / export, encrypted backup and restore, and screenshots.
 * It must be created while the activity is being built (it registers the file pickers).
 */
class Extras(
    private val a: AppCompatActivity,
    private val toast: (String) -> Unit
) {
    private val ui = Handler(Looper.getMainLooper())
    private var pendingAuth: (() -> Unit)? = null
    private var pendingPass: CharArray? = null
    private var pendingWithPasswords = false
    private var restoreBytes: ByteArray? = null

    private val authLauncher = a.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val run = pendingAuth
        pendingAuth = null
        if (r.resultCode == Activity.RESULT_OK) run?.invoke()
    }

    private val exportBookmarksLauncher = a.registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) {
            val n = Store.bookmarks().size
            if (write(uri, Backup.bookmarksHtml(Store.bookmarks()))) toast(if (n == 1) "1 bookmark saved" else "$n bookmarks saved") else toast("Could not save the file")
        }
    }

    private val importBookmarksLauncher = a.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = read(uri)
            if (bytes == null) {
                toast("Could not open the file")
            } else {
                val found = Backup.parseBookmarksHtml(String(bytes, Charsets.UTF_8))
                val added = Store.importBookmarks(found.map { it.first })
                for ((e, folder) in found) if (folder.isNotEmpty() && Store.folderOf(e.url).isEmpty()) Store.setFolder(e.url, folder)
                Store.flush()
                toast(if (found.isEmpty()) "No bookmarks found in this file" else (if (added == 1) "1 new bookmark added" else "$added new bookmarks added") +
                    (if (found.size > added) " (${found.size - added} were already saved)" else ""))
            }
        }
    }

    private val backupSaveLauncher = a.registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pass = pendingPass
        pendingPass = null
        if (uri != null && pass != null) {
            toast("Making the backup…")
            val withPw = pendingWithPasswords
            Thread {
                val ok = try {
                    write(uri, Backup.make(pass, withPw))
                } catch (e: Exception) {
                    false
                }
                java.util.Arrays.fill(pass, ' ')
                ui.post { toast(if (ok) "Backup saved. Keep your passphrase: it cannot be recovered." else "Backup failed") }
            }.start()
        }
    }

    private val backupOpenLauncher = a.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = read(uri)
            if (bytes == null) {
                toast("Could not open the file")
            } else {
                restoreBytes = bytes
                askPassphrase("Restore backup", "Passphrase of this backup", confirm = false, offerPasswords = false) { pass, _ ->
                    val data = restoreBytes
                    restoreBytes = null
                    if (data != null) {
                        toast("Restoring…")
                        Thread {
                            val msg = try {
                                val r = Backup.restore(data, pass)
                                "Restored: ${r.bookmarks} bookmarks, ${r.history} history entries, ${r.passwords} passwords"
                            } catch (e: Exception) {
                                e.message ?: "Restore failed"
                            }
                            java.util.Arrays.fill(pass, ' ')
                            ui.post { toast(msg) }
                        }.start()
                    }
                }
            }
        }
    }

    // ---------- helpers ----------
    private fun dp(v: Int): Int = (v * a.resources.displayMetrics.density).toInt()

    private fun write(uri: Uri, data: ByteArray): Boolean = try {
        a.contentResolver.openOutputStream(uri)?.use { it.write(data) } != null
    } catch (e: Exception) {
        false
    }

    private fun read(uri: Uri): ByteArray? = try {
        a.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (e: Exception) {
        null
    }

    private fun box(): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(8), dp(22), dp(4))
    }

    /** the phone's screen lock (fingerprint / PIN / pattern) must be confirmed before a password is shown or copied */
    private fun auth(run: () -> Unit) {
        val km = a.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isDeviceSecure) {
            run()
            return
        }
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("Rayan Browser", "Confirm it is you to use saved passwords")
        if (i == null) {
            run()
        } else {
            pendingAuth = run
            authLauncher.launch(i)
        }
    }

    private fun copy(label: String, text: String, secret: Boolean) {
        val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        if (secret && Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        }
        cm.setPrimaryClip(clip)
        if (secret) {
            toast("Password copied (cleared in 1 minute)")
            ui.postDelayed({
                try {
                    val now = cm.primaryClip
                    if (Build.VERSION.SDK_INT >= 28 && now != null && now.itemCount > 0 && now.getItemAt(0).text?.toString() == text) cm.clearPrimaryClip()
                } catch (_: Exception) {
                }
            }, 60000)
        } else {
            toast("Copied")
        }
    }

    /** asks for a passphrase (twice when a new one is made) */
    private fun askPassphrase(
        title: String, hint: String, confirm: Boolean, offerPasswords: Boolean,
        done: (CharArray, Boolean) -> Unit
    ) {
        val v = box()
        val e1 = EditText(a).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        v.addView(e1)
        val e2: EditText? = if (confirm) EditText(a).apply {
            this.hint = "Type it again"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else null
        if (e2 != null) v.addView(e2)
        val cb: CheckBox? = if (offerPasswords) CheckBox(a).apply {
            text = "Include saved passwords"
            isChecked = true
        } else null
        if (cb != null) v.addView(cb)
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(v)
            .setPositiveButton("OK") { _, _ ->
                val p1 = e1.text.toString()
                when {
                    p1.length < 6 && confirm -> toast("Use at least 6 characters")
                    p1.isEmpty() -> toast("Passphrase is empty")
                    confirm && e2 != null && e2.text.toString() != p1 -> toast("The two passphrases are not the same")
                    else -> done(p1.toCharArray(), cb?.isChecked == true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- saved passwords ----------
    fun showPasswords() {
        val list = Vault.all()
        if (!Vault.available) {
            AlertDialog.Builder(a)
                .setTitle("Saved passwords")
                .setMessage("The secure key store of this phone is not available, so passwords cannot be saved or read.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val b = AlertDialog.Builder(a).setTitle("Saved passwords (${list.size})")
        if (list.isEmpty()) {
            b.setMessage("Nothing saved yet. After you sign in to a website, Rayan asks if it should save the password.")
        } else {
            val names = list.map { it.host + "\n" + it.user.ifBlank { "(no username)" } }.toTypedArray()
            b.setItems(names) { _, which -> loginActions(list[which]) }
        }
        b.setNeutralButton("Never-saved sites") { _, _ -> neverList() }
        b.setPositiveButton("Close", null)
        b.show()
    }

    private fun neverList() {
        val s = Vault.never().toList().sorted()
        val b = AlertDialog.Builder(a).setTitle("Sites where passwords are never saved")
        if (s.isEmpty()) b.setMessage("No site is on this list.") else b.setMessage(s.joinToString("\n"))
        if (s.isNotEmpty()) b.setNegativeButton("Clear list") { _, _ -> Vault.clearNever(); toast("List cleared") }
        b.setPositiveButton("Close", null)
        b.show()
    }

    private fun loginActions(l: Vault.Login) {
        val items = arrayOf("Show password", "Copy password", "Copy username", "Delete")
        AlertDialog.Builder(a)
            .setTitle(l.host)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> auth {
                        AlertDialog.Builder(a)
                            .setTitle(l.host)
                            .setMessage((l.user.ifBlank { "(no username)" }) + "\n\n" + l.pass)
                            .setPositiveButton("Close", null)
                            .show()
                    }
                    1 -> auth { copy("password", l.pass, true) }
                    2 -> copy("username", l.user, false)
                    3 -> AlertDialog.Builder(a)
                        .setTitle("Delete this password?")
                        .setMessage(l.host + "\n" + l.user)
                        .setPositiveButton("Delete") { _, _ -> Vault.remove(l.id); toast("Deleted") }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .show()
    }

    /** the "Save password?" question after a sign-in */
    fun askSave(host: String, user: String, pass: String, update: Boolean) {
        val who = if (user.isBlank()) host else "$user ($host)"
        AlertDialog.Builder(a)
            .setTitle(if (update) "Update password?" else "Save password?")
            .setMessage(who)
            .setPositiveButton(if (update) "Update" else "Save") { _, _ ->
                toast(if (Vault.save(host, user, pass)) "Password saved" else "Could not save: secure key store is not available")
            }
            .setNeutralButton("Never for this site") { _, _ -> Vault.neverFor(host); toast("Passwords will not be saved for $host") }
            .setNegativeButton("Not now", null)
            .show()
    }

    /** more than one login for a site: the person picks */
    fun choose(host: String, logins: List<Vault.Login>, picked: (Vault.Login?) -> Unit) {
        val names = logins.map { it.user.ifBlank { "(no username)" } }.toTypedArray()
        AlertDialog.Builder(a)
            .setTitle("Sign in to $host")
            .setItems(names) { _, which -> picked(logins[which]) }
            .setNegativeButton("Cancel") { _, _ -> picked(null) }
            .setOnCancelListener { picked(null) }
            .show()
    }

    // ---------- bookmarks file, backup ----------
    private fun start(run: () -> Unit) = try {
        run()
    } catch (e: Exception) {
        toast("No file app found on this phone")
    }

    fun exportBookmarks() = start { exportBookmarksLauncher.launch("Rayan-bookmarks.html") }

    fun importBookmarks() = start { importBookmarksLauncher.launch(arrayOf("text/html", "text/*", "*/*")) }

    fun backup() = askPassphrase("Backup", "New passphrase (min 6 characters)", confirm = true, offerPasswords = true) { pass, withPw ->
        pendingPass = pass
        pendingWithPasswords = withPw
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        start { backupSaveLauncher.launch("Rayan-backup-$day.rayanbak") }
    }

    fun restore() = start { backupOpenLauncher.launch(arrayOf("*/*")) }

    // ---------- screenshot ----------
    /** saves what is on the screen inside [view] (the page) as a picture */
    fun screenshot(view: View, done: (Uri) -> Unit) {
        if (view.width <= 0 || view.height <= 0) {
            toast("Nothing to capture")
            return
        }
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val loc = IntArray(2)
        view.getLocationInWindow(loc)
        val r = Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)
        try {
            PixelCopy.request(a.window, r, bmp, { result ->
                if (result == PixelCopy.SUCCESS) savePicture(bmp, done) else toast("Could not capture the screen")
            }, ui)
        } catch (e: Exception) {
            toast("Could not capture the screen")
        }
    }

    /** saves a picture in the phone's Pictures folder */
    fun savePicture(bmp: Bitmap, done: (Uri) -> Unit) {
        Thread {
            val where = save(bmp)
            ui.post { if (where != null) done(where) else toast("Could not save the screenshot") }
        }.start()
    }

    private fun save(bmp: Bitmap): Uri? {
        val name = "Rayan-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".png"
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RayanBrowser")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = a.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
                a.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                cv.clear()
                cv.put(MediaStore.Images.Media.IS_PENDING, 0)
                a.contentResolver.update(uri, cv, null, null)
                uri
            } else {
                // Android 8 and 9: the phone's Pictures folder if the browser may write there, else its own folder
                val may = androidx.core.content.ContextCompat.checkSelfPermission(a, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                @Suppress("DEPRECATION")
                val dir = if (may) File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "RayanBrowser").apply { mkdirs() }
                else a.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return null
                val f = File(dir, name)
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (may) android.media.MediaScannerConnection.scanFile(a, arrayOf(f.path), null, null)
                Shared.uri(a, f)
            }
        } catch (e: Exception) {
            null
        }
    }
}
