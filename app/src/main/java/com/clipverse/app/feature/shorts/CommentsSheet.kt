package com.clipverse.app.feature.shorts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.ShortVideo

/** Comments of a video: read the list and (logged in) write a new comment. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    video: ShortVideo,
    canComment: Boolean,
    onSend: (String) -> Unit,
    onLogin: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CvColors.Surface
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
            Text(
                text = "${video.comments.size} comments",
                color = CvColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(12.dp))
            if (video.comments.isEmpty()) {
                Text("No comments yet. Be the first!", color = CvColors.TextSecondary, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(video.comments.asReversed()) { c ->
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = "@" + c.user.ifBlank { "user" },
                                color = CvColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(text = c.text, color = CvColors.TextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (canComment) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(200) },
                        placeholder = { Text("Add a comment...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = CvColors.TextPrimary,
                            unfocusedTextColor = CvColors.TextPrimary,
                            focusedBorderColor = CvColors.Pink,
                            unfocusedBorderColor = CvColors.Outline,
                            cursorColor = CvColors.Pink,
                            focusedPlaceholderColor = CvColors.TextSecondary,
                            unfocusedPlaceholderColor = CvColors.TextSecondary
                        )
                    )
                    TextButton(
                        enabled = text.isNotBlank(),
                        onClick = {
                            onSend(text)
                            text = ""
                        }
                    ) { Text("Send", color = if (text.isNotBlank()) CvColors.Pink else CvColors.TextSecondary) }
                }
            } else {
                TextButton(onClick = onLogin) { Text("Log in to comment", color = CvColors.Pink) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
