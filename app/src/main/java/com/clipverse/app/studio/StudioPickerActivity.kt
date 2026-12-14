package com.clipverse.app.studio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.clipverse.app.feature.proeditor.MediaPickerSheet

/** The video / photo picker of the app's editor, for the Studio editor. */
class StudioPickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF19D3E6))) {
                MediaPickerSheet(
                    onPicked = { list: List<Uri> ->
                        setResult(RESULT_OK, Intent().putParcelableArrayListExtra(PICKED, ArrayList(list)))
                        finish()
                    },
                    onDismiss = { finish() },
                    onSystemPicker = {
                        setResult(USE_PHONE_PICKER)
                        finish()
                    },
                    fullScreen = true
                )
            }
        }
    }

    companion object {
        const val PICKED = "picked"
        const val USE_PHONE_PICKER = RESULT_FIRST_USER
    }
}
