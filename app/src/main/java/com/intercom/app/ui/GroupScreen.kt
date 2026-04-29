package com.intercom.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.intercom.app.model.IntercomState
import com.intercom.app.model.Member
import com.intercom.app.model.UiEvent
import com.intercom.app.ui.theme.*
import com.intercom.app.viewmodel.GroupViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(
    viewModel: GroupViewModel,
    onNavigateBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val members by viewModel.members.collectAsStateWithLifecycle()
    val intercomState by viewModel.intercomState.collectAsStateWithLifecycle()
    val isBluetoothConnected by viewModel.isBluetoothConnected.collectAsStateWithLifecycle()
    val groupCode by viewModel.groupCode.collectAsStateWithLifecycle()
    val groupName by viewModel.groupName.collectAsStateWithLifecycle()

    // Permissions are already requested on LoginScreen before user can create/join a group
    // No need to request again here

    // Only handle Toast events here — navigation is handled in MainActivity
    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is UiEvent.NavigateBack -> onNavigateBack()
                is UiEvent.ShowToast -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                else -> {}
            }
        }
    }

    Scaffold(
        containerColor = Navy,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = groupName.ifBlank { "Group" },
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Code: $groupCode",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextHint
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.leaveGroup()
                        onNavigateBack()
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Leave", tint = TextSecondary)
                    }
                },
                actions = {
                    // Bluetooth indicator
                    AnimatedVisibility(visible = isBluetoothConnected) {
                        Text(
                            text = "🎧",
                            fontSize = 20.sp,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                    // Share / copy code
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Group Code", groupCode))
                        Toast.makeText(context, "Code copied!", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Share", color = Accent, fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NavyDark)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            // ── Members List ──────────────────────────────────────────────
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "${members.size} ${if (members.size == 1) "member" else "members"} online",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextHint,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                items(members, key = { it.id }) { member ->
                    MemberCard(member = member)
                }
            }

            // ── Always-On Status Bar ──────────────────────────────────────
            AlwaysOnStatusBar(
                intercomState = intercomState,
                isBluetoothConnected = isBluetoothConnected
            )
        }
    }
}

// ── Member Card ───────────────────────────────────────────────────────────────

@Composable
fun MemberCard(member: Member) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardBg,
        border = BorderStroke(
            width = if (member.isSpeaking) 1.5.dp else 1.dp,
            color = if (member.isSpeaking) Accent else Divider
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Avatar circle
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (member.isSpeaking) Accent.copy(alpha = 0.15f) else NavyVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = member.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    color = if (member.isSpeaking) Accent else TextSecondary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = member.name + if (member.isMe) " (You)" else "",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = when {
                        member.isSpeaking -> "Talking…"
                        member.isMuted    -> "Listening"
                        else              -> "Ready"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (member.isSpeaking) Accent else TextHint
                )
            }

            // Mic state icon
            if (member.isSpeaking) {
                SoundBars()
            } else {
                Text(
                    text = if (member.isMuted) "🔇" else "🎤",
                    fontSize = 18.sp
                )
            }
        }
    }
}

// ── Animated Sound Bars ───────────────────────────────────────────────────────

@Composable
fun SoundBars() {
    val bars = listOf(8.dp, 14.dp, 10.dp, 16.dp, 10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        bars.forEachIndexed { i, height ->
            val infiniteTransition = rememberInfiniteTransition(label = "bar$i")
            val animH by infiniteTransition.animateFloat(
                initialValue = 0.4f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(300 + i * 80, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "barAnim$i"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height * animH)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Accent)
            )
        }
    }
}

// ── Always-On Status Bar ──────────────────────────────────────────────────────

@Composable
fun AlwaysOnStatusBar(
    intercomState: IntercomState,
    isBluetoothConnected: Boolean
) {
    val pulseScale by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAnim"
    )

    val isConnected = intercomState is IntercomState.Transmitting
            || intercomState is IntercomState.Connected
            || intercomState is IntercomState.Listening

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavyDark
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: connection dot + status text
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .scale(if (isConnected) pulseScale else 1f)
                        .clip(CircleShape)
                        .background(
                            when (intercomState) {
                                is IntercomState.Transmitting,
                                is IntercomState.Connected,
                                is IntercomState.Listening -> Accent
                                is IntercomState.Connecting -> Warning
                                else -> TextHint
                            }
                        )
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when (intercomState) {
                        is IntercomState.Transmitting -> "Live • Mic open"
                        is IntercomState.Connected,
                        is IntercomState.Listening    -> "Connected"
                        is IntercomState.Connecting   -> "Connecting…"
                        is IntercomState.Error        -> intercomState.message
                        else                          -> "Disconnected"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isConnected) Accent else TextHint
                )
            }

            // Right: mic live indicator OR bluetooth badge
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isBluetoothConnected) {
                    Text("🎧", fontSize = 18.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                if (isConnected) {
                    Text("🎤", fontSize = 20.sp)
                }
            }
        }
    }
}