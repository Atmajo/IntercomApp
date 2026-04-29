package com.intercom.app.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.intercom.app.model.IntercomState
import com.intercom.app.model.UiEvent
import com.intercom.app.ui.theme.*
import com.intercom.app.viewmodel.GroupViewModel

@Composable
fun LoginScreen(
    viewModel: GroupViewModel,
    onNavigateToGroup: () -> Unit = {}
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val intercomState by viewModel.intercomState.collectAsStateWithLifecycle()

    var displayName by remember { mutableStateOf("") }
    var groupCode by remember { mutableStateOf("") }
    val isLoading = intercomState == IntercomState.Connecting
    var permissionsGranted by remember { mutableStateOf(false) }

    // ── Request required permissions at screen load ──────────────────────
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val recordAudioGranted = perms[Manifest.permission.RECORD_AUDIO] ?: false
        val bluetoothConnectGranted = perms[Manifest.permission.BLUETOOTH_CONNECT] ?: false
        val modifyAudioGranted = perms[Manifest.permission.MODIFY_AUDIO_SETTINGS] ?: false
        
        permissionsGranted = recordAudioGranted && bluetoothConnectGranted && modifyAudioGranted
        
        if (!permissionsGranted) {
            Toast.makeText(
                context,
                "Microphone, Bluetooth, and audio permissions are required to use Intercom",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    LaunchedEffect(Unit) {
        // Request permissions immediately when LoginScreen loads
        permLauncher.launch(
            arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.MODIFY_AUDIO_SETTINGS
            )
        )
    }

    // Only handle Toast events here — navigation is handled in MainActivity
    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is UiEvent.ShowToast -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                else -> {}
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Navy)
    ) {
        // Subtle gradient top decoration
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(NavyVariant, Navy)
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp)
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(64.dp))

            // Logo / Icon area
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(NavyVariant)
                    .border(1.dp, Divider, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "📡", fontSize = 36.sp)
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "INTERCOM",
                style = MaterialTheme.typography.headlineLarge,
                letterSpacing = 4.sp,
                color = TextPrimary
            )
            Text(
                text = "Voice. Instant. Together.",
                style = MaterialTheme.typography.bodyMedium,
                color = Accent,
                modifier = Modifier.padding(top = 6.dp)
            )

            Spacer(modifier = Modifier.height(48.dp))

            // ── Name Field ─────────────────────────────────────────────────
            IntercomTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = "Your display name",
                emoji = "👤",
                imeAction = ImeAction.Next,
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                )
            )

            Spacer(modifier = Modifier.height(32.dp))

            // ── Create Group ───────────────────────────────────────────────
            Button(
                onClick = {
                    if (displayName.isBlank()) {
                        Toast.makeText(context, "Enter your name first", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    focusManager.clearFocus()
                    viewModel.createGroup(displayName)
                },
                enabled = !isLoading && permissionsGranted,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = Navy
                )
            ) {
                Text(
                    text = "＋  Create New Group",
                    style = MaterialTheme.typography.titleMedium,
                    color = Navy
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Divider ────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = Divider)
                Text(
                    text = "  OR JOIN EXISTING  ",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextHint
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = Divider)
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Join Group Card ────────────────────────────────────────────
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = CardBg,
                border = BorderStroke(1.dp, Divider)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    IntercomTextField(
                        value = groupCode,
                        onValueChange = { groupCode = it.uppercase() },
                        label = "Group code  (e.g. ABC-123)",
                        emoji = "🔑",
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            if (displayName.isBlank()) {
                                Toast.makeText(context, "Enter your name first", Toast.LENGTH_SHORT).show()
                                return@OutlinedButton
                            }
                            if (groupCode.isBlank()) {
                                Toast.makeText(context, "Enter a group code", Toast.LENGTH_SHORT).show()
                                return@OutlinedButton
                            }
                            focusManager.clearFocus()
                            viewModel.joinGroup(displayName, groupCode)
                        },
                        enabled = !isLoading && permissionsGranted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Accent),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent)
                    ) {
                        Text("Join Group", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            // ── Loading / Error ────────────────────────────────────────────
            AnimatedVisibility(visible = isLoading) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(24.dp))
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Connecting…", color = TextHint, fontSize = 13.sp)
                }
            }

            if (intercomState is IntercomState.Error) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = (intercomState as IntercomState.Error).message,
                    color = Danger,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}

@Composable
fun IntercomTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    emoji: String,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = TextHint) },
        leadingIcon = { Text(emoji, fontSize = 18.sp) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            imeAction = imeAction
        ),
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            unfocusedBorderColor = Divider,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            cursorColor = Accent,
            focusedContainerColor = Surface,
            unfocusedContainerColor = Surface
        )
    )
}