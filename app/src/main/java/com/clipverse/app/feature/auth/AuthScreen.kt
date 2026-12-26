package com.clipverse.app.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.join.GiftBox
import com.clipverse.app.feature.join.GoogleButton
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinInvite
import com.clipverse.app.feature.join.Trust
import com.clipverse.app.feature.upload.CvLogo

/**
 * Join / log in. Google stands on top, because it needs no typing; e-mail stands below for everybody else.
 * Who never had an account on this phone sees "Join", all others see "Welcome back".
 * [onDone] is called when the user is logged in, and by the arrow at the top (the app then goes back to where it came from).
 */
@Composable
fun AuthScreen(onDone: () -> Unit, vm: AuthViewModel = viewModel()) {
    val context = LocalContext.current
    // which side is shown first (decided once, before anything of the state is read)
    var opened by rememberSaveable { mutableStateOf(false) }
    if (!opened) { opened = true; vm.fresh(signUp = JoinDoor.signUp ?: !JoinInvite.knows(context)); JoinDoor.signUp = null }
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
    // left without a login: what was wanted before (a like, a post) is not done later by surprise
    DisposableEffect(Unit) { onDispose { if (ServiceLocator.auth.user.value == null) JoinDoor.forget() } }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A1670), Color(0xFF140A24), Color(0xFF0B0614))))) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(10.dp))
            CvLogo(58.dp)
            Spacer(Modifier.height(12.dp))
            Text(if (state.signUp) "Join ClipVerse" else "Welcome back", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (state.signUp) "Free, and done in a few seconds with Google" else "Use the way you joined with",
                color = CvColors.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            if (state.signUp) { GiftBox(); Spacer(Modifier.height(16.dp)) }

            GoogleButton(state.loading) { vm.signInWithGoogle(findActivity(context) ?: context) }
            state.error?.let { Text(it, color = CvColors.Error, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) }
            state.info?.let { Text(it, color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(1.dp).background(CvColors.Outline))
                Text("  or with your e-mail  ", color = CvColors.TextSecondary, fontSize = 13.sp)
                Box(Modifier.weight(1f).height(1.dp).background(CvColors.Outline))
            }
            Spacer(Modifier.height(12.dp))

            if (state.signUp) {
                CvField(name, { name = it }, "Your name", KeyboardType.Text)
                Spacer(Modifier.height(10.dp))
            }
            CvField(email, { email = it }, "Email", KeyboardType.Email)
            Spacer(Modifier.height(10.dp))
            CvField(
                value = password,
                onChange = { password = it },
                label = if (state.signUp) "Password (6 letters or more)" else "Password",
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
            if (!state.signUp) Text(
                text = "Forgot password?",
                color = CvColors.Pink,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { vm.openReset(email) }
                    .padding(vertical = 10.dp, horizontal = 4.dp)
            ) else Spacer(Modifier.height(14.dp))

            GradientButton(
                text = if (state.signUp) "Create my account" else "Log in",
                onClick = { vm.submit(name, email, password) },
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text(if (state.signUp) "Already a member?" else "New here?", color = CvColors.TextSecondary, fontSize = 14.sp)
                TextButton(onClick = { vm.setSignUp(!state.signUp) }) { Text(if (state.signUp) "Log in" else "Join free", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
            if (state.signUp) { Spacer(Modifier.height(10.dp)); Trust() }
            Spacer(Modifier.height(20.dp))
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp).clip(CircleShape).clickable { if (!handled) { handled = true; onDone() } }.padding(10.dp).size(24.dp))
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
