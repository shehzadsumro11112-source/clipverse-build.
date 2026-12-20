package com.clipverse.app.studio

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The exported video Studio wants to post: the app opens the normal post screen for it. */
object StudioBridge {
    var post by mutableStateOf<String?>(null)
}

/** The button that opens the Studio editor. In the ClipVerse app the Studio is its own app now
 *  (VEXORA Creative Studio): the button opens VEXORA, or its Play Store page. */
@Composable
fun StudioCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF27282B))
            .border(1.dp, Color(0xFFE5B94E), RoundedCornerShape(18.dp))
            .clickable {
                if (com.clipverse.app.BuildConfig.IS_VEXORA) context.startActivity(Intent(context, StudioActivity::class.java))
                else com.clipverse.app.vexora.VexoraLink.openVexora(context)
            }
            .padding(16.dp)
    ) {
        Text("\uD83C\uDFAC  VEXORA Creative Studio", color = Color(0xFFE5B94E), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Our pro timeline editor app: 4 video and 4 audio tracks", color = Color(0xFFB8B9BE), fontSize = 12.sp)
    }
}
