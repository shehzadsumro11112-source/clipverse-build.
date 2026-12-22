package com.clipverse.app.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.delay

/** Forgot password without leaving the app: email -> 6-digit code + new password. */
@Composable
fun ResetPasswordDialog(
    state: AuthUiState,
    onSendCode: (String) -> Unit,
    onSetPassword: (code: String, password: String, repeat: String) -> Unit,
    onClose: () -> Unit
) {
    var email by rememberSaveable { mutableStateOf(state.resetEmail) }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.resetStep, state.resendAt) {
        while (state.resetStep == 2 && now < state.resendAt) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val wait = ((state.resendAt - now) / 1000).coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = { if (!state.resetBusy) onClose() },
        containerColor = CvColors.Surface,
        titleContentColor = CvColors.TextPrimary,
        textContentColor = CvColors.TextSecondary,
        title = { Text(if (state.resetStep == 1) "Forgot password" else "New password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.resetStep == 1) {
                    Text("We will send a 6-digit code to your email. You set the new password right here.")
                    ResetField(email, { email = it }, "Email", KeyboardType.Email)
                } else {
                    state.resetInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    // A new sender often lands in Spam at first: say it plainly, where nobody can miss it
                    Box(
                        Modifier.fillMaxWidth()
                            .background(CvColors.Pink.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                            .border(1.dp, CvColors.Pink.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            "No code in your Inbox? Open the Spam folder in your email. The code from ClipVerse may be there. Tap \"Not spam\" so the next one comes to your Inbox.",
                            color = CvColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    ResetField(code, { v -> code = v.filter { it.isDigit() }.take(6) }, "6-digit code", KeyboardType.NumberPassword)
                    ResetField(password, { password = it }, "New password", KeyboardType.Password, secret = true)
                    ResetField(repeat, { repeat = it }, "New password again", KeyboardType.Password, secret = true)
                    TextButton(
                        onClick = { onSendCode(state.resetEmail) },
                        enabled = wait == 0L && !state.resetBusy
                    ) { Text(if (wait > 0) "Send again in ${wait}s" else "Send the code again", color = CvColors.Pink) }
                }
                state.resetError?.let { Text(it, color = CvColors.Error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            if (state.resetBusy) {
                CircularProgressIndicator(color = CvColors.Pink, modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
            } else {
                TextButton(onClick = {
                    if (state.resetStep == 1) onSendCode(email) else onSetPassword(code, password, repeat)
                }) { Text(if (state.resetStep == 1) "Send code" else "Set new password", color = CvColors.Pink) }
            }
        },
        dismissButton = {
            TextButton(onClick = onClose, enabled = !state.resetBusy) { Text("Cancel", color = CvColors.TextSecondary) }
        }
    )
}

@Composable
private fun ResetField(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType, secret: Boolean = false) {
    var show by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (secret && !show) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { show = !show }) {
                    Icon(
                        if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (show) "Hide password" else "Show password",
                        tint = CvColors.TextSecondary
                    )
                }
            }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = CvColors.TextPrimary,
            unfocusedTextColor = CvColors.TextPrimary,
            focusedBorderColor = CvColors.Pink,
            unfocusedBorderColor = CvColors.Outline,
            focusedLabelColor = CvColors.Pink,
            unfocusedLabelColor = CvColors.TextSecondary,
            cursorColor = CvColors.Pink
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
