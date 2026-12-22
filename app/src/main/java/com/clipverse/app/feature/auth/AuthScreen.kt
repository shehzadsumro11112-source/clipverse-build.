package com.clipverse.app.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton

/**
 * Login / Sign up screen (dark purple-pink design).
 * [onDone] is called when the user is logged in (the app then goes back to where it came from).
 */
@Composable
fun AuthScreen(onDone: () -> Unit, vm: AuthViewModel = viewModel()) {
    val context = LocalContext.current
    val state = vm.state
    val user by ServiceLocator.auth.user.collectAsStateWithLifecycle()

    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    // Logged in (by any method) -> leave this screen.
    var handled by remember { mutableStateOf(false) }
    LaunchedEffect(user, state.done) {
        if (!handled && (user != null || state.done)) {
            handled = true   // leave only once (otherwise the Profile page below would be closed too)
            onDone()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CvColors.Background)
    ) {
        // soft glow behind the logo
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(CvColors.Purple.copy(alpha = 0.35f), Color.Transparent)
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(16.dp))
            // Logo
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CvColors.Gradient),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "ClipVerse", tint = Color.White, modifier = Modifier.size(44.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("ClipVerse", style = MaterialTheme.typography.headlineMedium, color = CvColors.TextPrimary)
            Text(
                if (state.signUp) "Create your account" else "Welcome back",
                style = MaterialTheme.typography.bodyLarge,
                color = CvColors.TextSecondary
            )
            Spacer(Modifier.height(24.dp))

            // Log in / Sign up switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CvColors.Surface)
                    .padding(4.dp)
            ) {
                ModeTab("Log in", !state.signUp, Modifier.weight(1f)) { vm.setSignUp(false) }
                ModeTab("Sign up", state.signUp, Modifier.weight(1f)) { vm.setSignUp(true) }
            }
            Spacer(Modifier.height(18.dp))

            if (state.signUp) {
                CvField(name, { name = it }, "Name", KeyboardType.Text)
                Spacer(Modifier.height(12.dp))
            }
            CvField(email, { email = it }, "Email", KeyboardType.Email)
            Spacer(Modifier.height(12.dp))
            CvField(
                value = password,
                onChange = { password = it },
                label = "Password",
                keyboardType = KeyboardType.Password,
                visual = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    Text(
                        text = if (showPassword) "Hide" else "Show",
                        color = CvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showPassword = !showPassword }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            )

            if (!state.signUp) {
                Text(
                    text = "Forgot password?",
                    color = CvColors.Pink,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.End)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { vm.openReset(email) }
                        .padding(vertical = 10.dp, horizontal = 4.dp)
                )
            } else {
                Spacer(Modifier.height(12.dp))
            }

            state.error?.let {
                Text(it, color = CvColors.Error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
            }
            state.info?.let {
                Text(it, color = CvColors.TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
            }

            if (state.loading) {
                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CvColors.Pink, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            } else {
                GradientButton(
                    text = if (state.signUp) "Create account" else "Log in",
                    onClick = { vm.submit(name, email, password) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(CvColors.Outline))
                Text("  or  ", color = CvColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.weight(1f).height(1.dp).background(CvColors.Outline))
            }
            Spacer(Modifier.height(18.dp))

            OutlinedButton(
                onClick = { vm.signInWithGoogle(context) },
                enabled = !state.loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, CvColors.Outline)
            ) {
                Text("Continue with Google", color = CvColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (state.resetStep > 0) {
        ResetPasswordDialog(
            state = state,
            onSendCode = vm::sendResetCode,
            onSetPassword = vm::setNewPassword,
            onClose = vm::closeReset
        )
    }
}

@Composable
private fun ModeTab(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) CvColors.SurfaceHigh else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) CvColors.TextPrimary else CvColors.TextSecondary,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun CvField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: @Composable (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = visual,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = CvColors.TextPrimary,
            unfocusedTextColor = CvColors.TextPrimary,
            focusedBorderColor = CvColors.Pink,
            unfocusedBorderColor = CvColors.Outline,
            focusedLabelColor = CvColors.Pink,
            unfocusedLabelColor = CvColors.TextSecondary,
            cursorColor = CvColors.Pink,
            focusedContainerColor = CvColors.Surface,
            unfocusedContainerColor = CvColors.Surface
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
