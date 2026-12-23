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
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The screens added in 3.1: saved passwords, "Privacy & security" (HTTPS-only, secure DNS, pull to refresh),
 * bookmark file import / export, encrypted backup and restore, and screenshots.
 * It must be created while the activity is being built (it registers the file pickers).
 */
class Extras(
    private val a: AppCompatActivity,
    private val toast: (String) -> Unit,
    private val restart: () -> Unit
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
            if (write(uri, Backup.bookmarksHtml(Store.bookmarks()))) toast("$n bookmarks saved") else toast("Could not save the file")
        }
    }

    private val importBookmarksLauncher = a.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = read(uri)
            if (bytes == null) {
                toast("Could not open the file")
            } else {
                val found = Backup.parseBookmarksHtml(String(bytes, Charsets.UTF_8))
                val added = Store.importBookmarks(found)
                Store.flush()
                toast(if (found.isEmpty()) "No bookmarks found in this file" else "$added new bookmarks added (${found.size - added} were already saved)")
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

    private fun label(text: String, size: Float = 14f): TextView = TextView(a).apply {
        this.text = text
        textSize = size
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun button(text: String, action: () -> Unit): Button = Button(a).apply {
        this.text = text
        setAllCaps(false)
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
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

    // ---------- Privacy & security ----------
    fun showSecurity(onPullChanged: () -> Unit) {
        val sv = ScrollView(a)
        val v = box()
        sv.addView(v)

        val swSave = SwitchCompat(a).apply { text = "Offer to save passwords"; isChecked = Store.savePasswords }
        val swPull = SwitchCompat(a).apply { text = "Pull down to refresh (beta)"; isChecked = Store.pullRefresh }
        val swHttps = SwitchCompat(a).apply { text = "HTTPS-only mode (needs restart)"; isChecked = Store.httpsOnly }
        val swVgest = SwitchCompat(a).apply { text = "Video gestures (volume, brightness, skip)"; isChecked = Store.videoGestures }
        val swVland = SwitchCompat(a).apply { text = "Full screen video turns to landscape"; isChecked = Store.videoAutoLandscape }
        for (s in listOf(swSave, swPull, swHttps, swVgest, swVland)) {
            s.setPadding(0, dp(10), 0, dp(10))
            v.addView(s)
        }
        v.addView(label("Pull to refresh reloads the page when you pull down at its very top. Some web apps with their own scrolling can trigger it by mistake, so it is off by default.", 12f))
        v.addView(label("HTTPS-only mode opens sites only over a secure connection. Sites that only work with http:// will not open while it is on.", 12f))

        v.addView(label("Video: in full screen slide up/down on the right for volume, on the left for brightness, slide sideways to jump, double tap the left or right side to skip 10 seconds. Buttons at the top right turn the screen and change the speed.", 12f))
        v.addView(label("Secure DNS (needs restart)", 15f))
        val rg = RadioGroup(a)
        val names = listOf("Off (use the network's DNS)", "Cloudflare", "Google", "Quad9")
        for ((i, n) in names.withIndex()) {
            rg.addView(RadioButton(a).apply { id = 1000 + i; text = n })
        }
        rg.check(1000 + Store.dohMode.coerceIn(0, 3))
        v.addView(rg)

        v.addView(label("Passwords, bookmarks and backup", 15f))
        v.addView(button("Saved passwords") { showPasswords() })
        v.addView(button("Export bookmarks (HTML file)") {
            exportBookmarksLauncher.launch("Rayan-bookmarks.html")
        })
        v.addView(button("Import bookmarks (HTML file)") {
            importBookmarksLauncher.launch(arrayOf("text/html", "text/*", "*/*"))
        })
        v.addView(button("Backup everything (encrypted file)") {
            askPassphrase("Backup", "New passphrase (min 6 characters)", confirm = true, offerPasswords = true) { pass, withPw ->
                pendingPass = pass
                pendingWithPasswords = withPw
                val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                backupSaveLauncher.launch("Rayan-backup-$day.rayanbak")
            }
        })
        v.addView(button("Restore from backup file") {
            backupOpenLauncher.launch(arrayOf("*/*"))
        })
        v.addView(label("A backup is one encrypted file. Save it to Google Drive or any cloud app from the file screen, and restore it on another phone with the same passphrase. It is not automatic sync.", 12f))

        AlertDialog.Builder(a)
            .setTitle("Privacy & security")
            .setView(sv)
            .setPositiveButton("Done") { _, _ ->
                Store.savePasswords = swSave.isChecked
                Store.videoGestures = swVgest.isChecked
                Store.videoAutoLandscape = swVland.isChecked
                if (swPull.isChecked != Store.pullRefresh) {
                    Store.pullRefresh = swPull.isChecked
                    onPullChanged()
                }
                val doh = (rg.checkedRadioButtonId - 1000).coerceIn(0, 3)
                val engineChanged = swHttps.isChecked != Store.httpsOnly || doh != Store.dohMode
                Store.httpsOnly = swHttps.isChecked
                Store.dohMode = doh
                if (engineChanged) {
                    AlertDialog.Builder(a)
                        .setTitle("Restart needed")
                        .setMessage("HTTPS-only and Secure DNS start working after the browser restarts. Restart now?")
                        .setPositiveButton("Restart now") { _, _ -> restart() }
                        .setNegativeButton("Later", null)
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- screenshot ----------
    /** saves what is on the screen inside [view] (the page) as a picture */
    fun screenshot(view: View) {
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
                if (result == PixelCopy.SUCCESS) {
                    Thread {
                        val where = save(bmp)
                        ui.post { toast(if (where != null) "Screenshot saved: $where" else "Could not save the screenshot") }
                    }.start()
                } else {
                    toast("Could not capture the screen")
                }
            }, ui)
        } catch (e: Exception) {
            toast("Could not capture the screen")
        }
    }

    private fun save(bmp: Bitmap): String? {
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
                "Pictures/RayanBrowser/$name"
            } else {
                val dir = a.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return null
                val f = File(dir, name)
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                f.absolutePath
            }
        } catch (e: Exception) {
            null
        }
    }
}
