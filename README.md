# IntercomApp — Project History & Context

## Project Overview
An Android intercom/walkie-talkie app built with Kotlin + Jetpack Compose.
Users join a group via a code and can speak to each other in real-time using
WebRTC peer-to-peer audio. The mic is always ON when in a group — no button needed.
Bluetooth helmet headsets are supported for hands-free use.

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose (NOT XML layouts) |
| Architecture | MVVM (ViewModel + StateFlow) |
| Navigation | Navigation Compose with NavHost |
| Real-time audio | WebRTC via `io.getstream:stream-webrtc-android:1.3.3` |
| Signaling | Firebase Firestore |
| Auth | Firebase Anonymous Auth |
| Build system | Gradle Kotlin DSL (`.gradle.kts`) |
| Version catalog | `gradle/libs.versions.toml` |
| Min SDK | 26 |
| Target SDK | 35 |
| Compile SDK | 35 |
| Java/Kotlin JVM | 21 (via `kotlin { jvmToolchain(21) }`) |
| AGP | 9.0.1 |
| Kotlin | 2.0.21 |

---

## Package Structure

```
com.intercom.app/
├── ui/
│   ├── MainActivity.kt         ← Single activity, hosts NavHost
│   ├── LoginScreen.kt          ← Create or join a group
│   ├── GroupScreen.kt          ← Main intercom screen (members + status bar)
│   └── theme/
│       └── Theme.kt            ← All colors, typography, MaterialTheme setup
├── viewmodel/
│   └── GroupViewModel.kt       ← All business logic, state, BT + WebRTC lifecycle
├── webrtc/
│   ├── WebRTCManager.kt        ← PeerConnection management, audio routing
│   └── SignalingClient.kt      ← Firestore offer/answer/ICE exchange
├── service/
│   └── IntercomForegroundService.kt  ← Keeps mic alive in background
├── model/
│   └── Models.kt               ← Member, Group, IntercomState, UiEvent
└── utils/
    └── BluetoothHeadsetManager.kt    ← BT SCO lifecycle, headset button detection
```

---

## Navigation Flow

```
App Launch
    ↓
SplashScreen (1.8s animated logo, Routes.SPLASH)
    ↓  popUpTo(SPLASH) inclusive
LoginScreen (Routes.LOGIN)
    ↓  UiEvent.NavigateToGroup → popUpTo(LOGIN) inclusive
GroupScreen (Routes.GROUP)
    ↓  UiEvent.NavigateBack / onNavigateBack() → popUpTo(GROUP) inclusive
LoginScreen
```

### Navigation Rules
- `MainActivity` owns the `NavController`
- Navigation triggered via `UiEvent.NavigateToGroup` and `UiEvent.NavigateBack`
  from `GroupViewModel` collected in `MainActivity`
- Both `LoginScreen` and `GroupScreen` also accept optional nav lambdas:
  - `LoginScreen(viewModel, onNavigateToGroup: () -> Unit = {})`
  - `GroupScreen(viewModel, onNavigateBack: () -> Unit = {})`

---

## Screen Descriptions

### LoginScreen
- Text field for display name
- Button: **Create New Group** → calls `viewModel.createGroup()` which generates
  a random 6-char code (e.g. `ABC-123`) and stores it in Firestore
- Card with text field + button: **Join Group** → calls `viewModel.joinGroup()`
- Loading indicator while connecting
- Error state shown inline

### GroupScreen
- `TopAppBar` with group name, group code, share button (copies code to clipboard),
  Bluetooth indicator (🎧 emoji when headset connected)
- Back arrow calls `viewModel.leaveGroup()` then `onNavigateBack()`
- `LazyColumn` of `MemberCard` composables — one per member in group
- `AlwaysOnStatusBar` at bottom — shows live status, pulsing dot, 🎤 emoji
- **No mic toggle button** — mic is always ON when in group

### MemberCard
- Avatar circle with first letter of name
- Name + speaking status text
- Animated `SoundBars()` when member is speaking
- Green accent border when speaking

---

## WebRTC Architecture

### Signaling via Firestore

```
groups/{groupId}/
  members/{userId}     → { name, isMuted, joinedAt }
  calls/{id1}_{id2}/   → canonical doc, smaller userId first
    offer              → { sdp, type }
    answer             → { sdp, type }
    callerCandidates/{n} → ICE candidate
    calleeCandidates/{n} → ICE candidate
```

### Connection Flow
1. User A joins → `joinGroup()` → writes to `members/`, gets `joinedAt` timestamp
2. User A calls `getExistingMembers()` → connects to anyone already there
3. User A listens via `listenForNewMembers(myJoinedAt)` → connects to anyone who joins after
4. For each peer: `connectToPeer(remoteUserId)` is called
5. **Caller** = user whose userId string is smaller (alphabetically)
6. Caller creates offer → sends via Firestore → Callee receives, creates answer
7. Both sides exchange ICE candidates via `callerCandidates` / `calleeCandidates`

### Audio Track Rule (Critical)
- ONE `AudioSource` shared globally
- ONE **unique** `AudioTrack` created per `PeerConnection` — they cannot be shared
- Track IDs follow pattern: `audio_{remoteUserId}_{counter}`
- `setMicEnabled()` toggles ALL tracks across ALL peer connections

### UNIFIED_PLAN (Important)
- We use `SdpSemantics.UNIFIED_PLAN` — do NOT use `OfferToReceiveAudio` constraint
- Use empty `MediaConstraints()` for both `createOffer` and `createAnswer`
- Transceiver direction controls send/receive, not SDP constraints

---

## Bluetooth (SCO) Architecture

### Why SCO Matters
- A2DP = music profile, output only, no mic
- **SCO** = voice profile, bidirectional mic + earpiece — required for this app
- SCO must be started and confirmed BEFORE WebRTC captures audio

### Initialization Order (Critical)
```
joinGroup() called
    ↓
initBluetooth()        ← register BT receiver, start SCO if headset present
    ↓
delay(800ms)           ← wait for SCO to negotiate (if headset connected)
    ↓
initWebRTC(bluetoothScoOn = bluetoothManager?.isScoOn)
    ↓
WebRTCManager.initialize(bluetoothScoOn)
    → if SCO active: isSpeakerphoneOn = false (BT headset handles output)
    → if no SCO: isSpeakerphoneOn = true (phone speaker)
```

### SCO Retry Logic
- If SCO disconnects unexpectedly, retries up to 5 times with 500ms × attempt backoff
- On headset disconnect: falls back to speakerphone automatically

### Headset Button (Play/Pause)
- Detected via `Intent.ACTION_MEDIA_BUTTON` with `KEYCODE_MEDIA_PLAY_PAUSE`
  or `KEYCODE_HEADSETHOOK`
- Calls `onButtonPressed()` → `viewModel.onBluetoothButtonPressed()` → mutes/unmutes mic
- Note: mic is always ON by default, button only temporarily mutes

### BluetoothHeadsetManager lifecycle
- Owned by `GroupViewModel` (not GroupScreen) so it persists through recomposition
- `register()` called in `initBluetooth()` before WebRTC
- `unregister()` called in `leaveGroup()` and `onCleared()`

---

## State Management

### IntercomState (sealed class)
```kotlin
Idle          // not in a group
Connecting    // joining in progress
Connected     // in group, mic about to turn on
Transmitting  // mic ON, sending audio
Listening     // mic temporarily muted
Error(msg)    // something went wrong
```

### UiEvent (sealed class)
```kotlin
ShowToast(message)   // display a Toast
NavigateToGroup      // go to GroupScreen
NavigateBack         // go back to LoginScreen
```

### Key StateFlows in GroupViewModel
```kotlin
intercomState: StateFlow<IntercomState>
members: StateFlow<List<Member>>
isMicOn: StateFlow<Boolean>
isBluetoothConnected: StateFlow<Boolean>
groupCode: StateFlow<String>
groupName: StateFlow<String>
uiEvents: SharedFlow<UiEvent>
```

---

## Theme (Theme.kt)

All colors defined as Kotlin `Color` objects — NOT in `colors.xml`:

```kotlin
Navy         = Color(0xFF0D1B2A)   // background
NavyDark     = Color(0xFF070E16)   // top/bottom bars
NavyVariant  = Color(0xFF1B2E42)   // cards, avatar bg
Accent       = Color(0xFF00E5A0)   // green — active/speaking/connected
CardBg       = Color(0xFF162535)
Divider      = Color(0xFF1E3550)
TextPrimary  = Color(0xFFFFFFFF)
TextSecondary= Color(0xFF8BA4BE)
TextHint     = Color(0xFF4A6578)
Danger       = Color(0xFFFF4D6A)
Warning      = Color(0xFFFFB800)
```

`themes.xml` only has 5 lines — just enough for the window background color before
Compose takes over. All real theming is in `Theme.kt`.

---

## Gradle / Build Config

### `libs.versions.toml` key versions
```toml
agp                  = "9.0.1"
kotlin               = "2.0.21"
coreKtx              = "1.10.1"
lifecycleRuntimeKtx  = "2.6.1"
activityCompose      = "1.8.0"
composeBom           = "2024.09.00"
firebaseBom          = "34.12.0"
coroutines           = "1.8.1"
streamWebrtc         = "1.3.3"
navigationCompose    = "2.7.7"
```

### `app/build.gradle.kts` key settings
```kotlin
compileSdk = 35
minSdk = 26
targetSdk = 35
kotlin { jvmToolchain(21) }   // NOT kotlinOptions { jvmTarget }
buildFeatures { compose = true; viewBinding = true }
```

### Known AGP 9.x Rules
- `kotlinOptions { jvmTarget }` is REMOVED — use `kotlin { jvmToolchain(21) }`
- Firebase `-ktx` suffixes are GONE — use `firebase-firestore` not `firebase-firestore-ktx`

---

## AndroidManifest.xml Key Points
- Single activity: `.ui.MainActivity` — NOT `.MainActivity` (caused ClassNotFoundException)
- `android:enableOnBackInvokedCallback="true"` on `<application>`
- `IntercomForegroundService` declared with `foregroundServiceType="microphone"`
- No `BluetoothHeadsetReceiver` in manifest — BT receiver registered in code

---

## Files That No Longer Exist (Deleted During Migration)

These existed in early versions but were removed when migrating from XML to Compose:

```
SplashActivity.kt         → SplashScreen composable in MainActivity.kt
LoginActivity.kt          → LoginScreen.kt
GroupActivity.kt          → GroupScreen.kt
MemberAdapter.kt          → MemberCard() composable in GroupScreen.kt
BluetoothHeadsetReceiver.kt → BluetoothHeadsetManager.kt (registered in code)
AudioRouteManager.kt      → merged into BluetoothHeadsetManager.kt
Member.kt                 → merged into Models.kt
Group.kt                  → merged into Models.kt
res/layout/*.xml          → all replaced by Compose
res/drawable/ic_*.xml     → replaced by emoji + Material Icons in Compose
res/drawable/bg_*.xml     → replaced by Compose shape modifiers
```

---

## Common Errors Encountered & Fixed

| Error | Cause | Fix |
|---|---|---|
| `ClassNotFoundException: com.intercom.app.MainActivity` | Manifest had `.MainActivity` not `.ui.MainActivity` | Fixed package path in manifest |
| `Unresolved reference 'kotlinOptions'` | AGP 9.x removed it | Use `kotlin { jvmToolchain(21) }` |
| `Unresolved reference 'launch'` in `LaunchedEffect` | `launch` needs a scope | Wrap in `coroutineScope { }` |
| `Unresolved reference 'MainActivity'` in service | Cross-package KClass resolution fails | Use `setClassName(packageName, "com.intercom.app.ui.MainActivity")` |
| App crashes immediately | Old APK cached on device | `adb uninstall com.intercom.app` then clean install |
| `Failed to create group: internal error` | Anonymous Auth not enabled | Enable in Firebase Console → Authentication → Anonymous |
| Only one device can speak | Single `AudioTrack` reused across PeerConnections | Create unique `AudioTrack` per `PeerConnection` from shared `AudioSource` |
| Bluetooth audio not routing | SCO not started before WebRTC | `initBluetooth()` → delay 800ms → `initWebRTC()` |
| `Redeclaration: SimpleSdpObserver` | `str_replace` merged two class versions | Full file overwrite |

---

## Current App Behavior (Working State)

1. App launches → splash screen → login screen
2. User enters name → creates group (gets code like `ABC-123`) OR joins with existing code
3. Firebase Anonymous Auth signs in silently
4. Bluetooth headset detected → SCO negotiated → WebRTC initializes
5. User lands on GroupScreen → mic turns ON automatically
6. All members in the group can hear each other in real-time via WebRTC P2P
7. Members list shows who is speaking (animated sound bars + green border)
8. Headset play/pause button temporarily mutes/unmutes
9. Back arrow → leaves group, mic off, back to login screen
10. Foreground service notification keeps audio alive when app is backgrounded

---

## What Is NOT Yet Implemented

- Joiner accept or reject
- Allow overlay on another app
- Exit call on only clicking hangup button
- BUG: leaving session and again joining it doesn't work
- Push notifications when someone joins your group
- Group persistence (groups currently exist only while members are in them)
- More than 2 devices in the same group (mesh P2P for 3+ users needs testing)
- TURN server (currently only STUN — works on same WiFi, may fail on different networks)
- User accounts (currently anonymous only)
- Group history / recent groups
- Mute indicator visible to other members in real-time