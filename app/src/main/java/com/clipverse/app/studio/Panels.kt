package com.clipverse.app.studio

import com.clipverse.app.R
import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

val TITLE_COLORS = intArrayOf(
    -1, 0xFF000000.toInt(), 0xFFFFD56A.toInt(), 0xFFFF4B4B.toInt(),
    0xFF4DA3FF.toInt(), 0xFF5FE09A.toInt(), 0xFFFF6FD0.toInt(), 0xFFFF9A3D.toInt()
)

/** Builds the content of the small editing dialogs. */
class Form(val activity: Activity) {
    val box = LinearLayout(activity)

    init {
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    fun label(text: String): TextView {
        val view = TextView(activity)
        view.text = text
        view.textSize = 11f
        view.setTextColor(0xFFE5B94E.toInt())
        box.addView(view)
        return view
    }

    /** Returns a function that moves the slider without reporting a change. */
    fun slider(name: String, min: Float, max: Float, value: Float, unit: (Float) -> String, onChange: (Float) -> Unit): (Float) -> Unit {
        val title = label(name + ": " + unit(value))
        val bar = SeekBar(activity)
        bar.max = 200
        bar.progress = Math.round((value - min) / (max - min) * 200)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seek: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = min + (max - min) * progress / 200f
                title.text = name + ": " + unit(v)
                onChange(v)
            }

            override fun onStartTrackingTouch(seek: SeekBar) {}
            override fun onStopTrackingTouch(seek: SeekBar) {}
        })
        box.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)))
        return { v: Float ->
            bar.progress = Math.round((v - min) / (max - min) * 200)
            title.text = name + ": " + unit(v)
        }
    }

    /** A row of buttons where one is selected. */
    fun choices(names: Array<String>, selected: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(activity)
        val buttons = ArrayList<TextView>()
        for (i in names.indices) {
            val b = TextView(activity)
            b.text = names[i]
            b.textSize = 10f
            b.gravity = Gravity.CENTER
            b.setTextColor(0xFFE4E4E6.toInt())
            b.setBackgroundResource(R.drawable.studio_btn)
            b.isSelected = i == selected
            b.setOnClickListener {
                for (j in buttons.indices) buttons[j].isSelected = j == i
                onPick(i)
            }
            buttons.add(b)
            val params = LinearLayout.LayoutParams(0, dp(30), 1f)
            params.setMargins(dp(1), dp(2), dp(1), dp(2))
            row.addView(b, params)
        }
        box.addView(row)
    }

    fun swatches(selected: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(activity)
        val views = ArrayList<TextView>()
        for (i in TITLE_COLORS.indices) {
            val s = TextView(activity)
            s.setBackgroundColor(TITLE_COLORS[i])
            s.gravity = Gravity.CENTER
            s.setTextColor(if (i == 1) -1 else 0xFF000000.toInt())
            s.text = if (TITLE_COLORS[i] == selected) "✓" else ""
            s.setOnClickListener {
                for (v in views) v.text = ""
                s.text = "✓"
                onPick(TITLE_COLORS[i])
            }
            views.add(s)
            val params = LinearLayout.LayoutParams(0, dp(26), 1f)
            params.setMargins(dp(2), dp(2), dp(2), dp(2))
            row.addView(s, params)
        }
        box.addView(row)
    }

    fun button(text: String, onClick: () -> Unit): TextView {
        val b = TextView(activity)
        b.text = text
        b.textSize = 11f
        b.gravity = Gravity.CENTER
        b.setTextColor(0xFFE4E4E6.toInt())
        b.setBackgroundResource(R.drawable.studio_btn)
        b.setOnClickListener { onClick() }
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
        params.setMargins(0, dp(3), 0, dp(3))
        box.addView(b, params)
        return b
    }

    /** Closes the dialog as if Done was pressed. */
    var close: () -> Unit = {}

    fun textField(value: String, onChange: (String) -> Unit) {
        val input = EditText(activity)
        input.setText(value)
        input.textSize = 13f
        input.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                onChange(s.toString())
            }
        })
        box.addView(input)
    }

    /**
     * Shows the form on the left side, so the Recorder stays visible while editing.
     * [onClose] gets true for Done and false for Cancel.
     */
    fun show(title: String, onClose: (Boolean) -> Unit) {
        val scroll = ScrollView(activity)
        scroll.addView(box)
        var kept = true
        val dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("Done", null)
            .setNegativeButton("Cancel") { _: DialogInterface, _: Int -> kept = false }
            .create()
        dialog.setOnDismissListener { onClose(kept) }
        close = { dialog.dismiss() }
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        val window = dialog.window ?: return
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setGravity(Gravity.LEFT)
        window.setLayout((activity.window.decorView.width * 0.44f).toInt(), WindowManager.LayoutParams.MATCH_PARENT)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }
}
