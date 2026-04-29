package com.intercom.app.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.intercom.app.model.IntercomState
import com.intercom.app.model.Member
import com.intercom.app.model.UiEvent
import com.intercom.app.utils.BluetoothHeadsetManager
import com.intercom.app.webrtc.SignalingClient
import com.intercom.app.webrtc.WebRTCManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class GroupViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "GroupViewModel"
    }

    // ── Public state ──────────────────────────────────────────────────────

    private val _intercomState = MutableStateFlow<IntercomState>(IntercomState.Idle)
    val intercomState: StateFlow<IntercomState> = _intercomState.asStateFlow()

    private val _members = MutableStateFlow<List<Member>>(emptyList())
    val members: StateFlow<List<Member>> = _members.asStateFlow()

    private val _isMicOn = MutableStateFlow(false)
    val isMicOn: StateFlow<Boolean> = _isMicOn.asStateFlow()

    private val _isBluetoothConnected = MutableStateFlow(false)
    val isBluetoothConnected: StateFlow<Boolean> = _isBluetoothConnected.asStateFlow()

    private val _groupCode = MutableStateFlow("")
    val groupCode: StateFlow<String> = _groupCode.asStateFlow()

    private val _groupName = MutableStateFlow("")
    val groupName: StateFlow<String> = _groupName.asStateFlow()

    private val _uiEvents = MutableSharedFlow<UiEvent>()
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    // ── Internals ─────────────────────────────────────────────────────────

    private val auth = FirebaseAuth.getInstance()
    private val db   = FirebaseFirestore.getInstance()

    private var signalingClient: SignalingClient? = null
    private var webRTCManager: WebRTCManager? = null
    private var bluetoothManager: BluetoothHeadsetManager? = null
    private var currentGroupId = ""
    private var myJoinedAt = 0L

    val myUserId: String get() = auth.currentUser?.uid ?: ""

    // ── Auth ──────────────────────────────────────────────────────────────

    private suspend fun ensureSignedIn() {
        if (auth.currentUser == null) auth.signInAnonymously().await()
    }

    // ── Create Group ──────────────────────────────────────────────────────

    fun createGroup(displayName: String) {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Creating group for: $displayName")
                ensureSignedIn()
                val code = generateCode()
                db.collection("groups").document().set(
                    mapOf(
                        "code"      to code,
                        "name"      to "$displayName's Group",
                        "createdBy" to myUserId,
                        "createdAt" to System.currentTimeMillis()
                    )
                ).await()
                Log.d(TAG, "Group created with code: $code")
                // Auto-join the created group
                joinGroup(displayName, code)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create group: ${e.message}", e)
                _uiEvents.emit(UiEvent.ShowToast("Failed to create group: ${e.message}"))
            }
        }
    }

    // ── Join Group ────────────────────────────────────────────────────────

    // ── Join Group (Show Members) ────────────────────────────────────────

    private var currentDisplayName = ""

    fun joinGroup(displayName: String, groupCode: String) {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Starting joinGroup: displayName=$displayName, groupCode=$groupCode")
                _intercomState.value = IntercomState.Connecting
                ensureSignedIn()
                currentDisplayName = displayName

                val snap = db.collection("groups")
                    .whereEqualTo("code", groupCode.uppercase().trim())
                    .limit(1).get().await()

                if (snap.isEmpty) {
                    Log.w(TAG, "Group not found for code: $groupCode")
                    _intercomState.value = IntercomState.Error("Group not found")
                    _uiEvents.emit(UiEvent.ShowToast("Group code not found"))
                    return@launch
                }

                val groupDoc = snap.documents.first()
                currentGroupId = groupDoc.id
                _groupCode.value = groupCode.uppercase().trim()
                _groupName.value = groupDoc.getString("name") ?: "Group"
                Log.d(TAG, "Found group: currentGroupId=$currentGroupId, groupName=${_groupName.value}")

                // Just load members, don't initialize WebRTC yet
                loadGroupMembers(displayName)

                _intercomState.value = IntercomState.Connected
                Log.d(TAG, "Successfully joined group, navigating to Member Management")
                _uiEvents.emit(UiEvent.NavigateToMemberManagement)

            } catch (e: Exception) {
                Log.e(TAG, "Error joining group: ${e.message}", e)
                _intercomState.value = IntercomState.Error(e.message ?: "Unknown error")
                _uiEvents.emit(UiEvent.ShowToast("Error joining: ${e.message}"))
            }
        }
    }

    // ── Start Call (Initialize WebRTC) ────────────────────────────────────

    fun startCall() {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Starting call...")
                // Init Bluetooth FIRST — SCO must be active before WebRTC captures audio
                Log.d(TAG, "Initializing Bluetooth...")
                initBluetooth()

                // Small delay to let SCO negotiate if headset is connected
                if (_isBluetoothConnected.value) {
                    Log.d(TAG, "Bluetooth connected, waiting 800ms for SCO negotiation...")
                    delay(800)
                }

                // Then init WebRTC with current BT state
                Log.d(TAG, "Initializing WebRTC...")
                initWebRTC(currentDisplayName)

                _intercomState.value = IntercomState.Connected
                Log.d(TAG, "Successfully started call, navigating to GroupScreen")
                _uiEvents.emit(UiEvent.NavigateToGroup)

            } catch (e: Exception) {
                Log.e(TAG, "Error starting call: ${e.message}", e)
                _intercomState.value = IntercomState.Error(e.message ?: "Unknown error")
                _uiEvents.emit(UiEvent.ShowToast("Error starting call: ${e.message}"))
            }
        }
    }

    // ── Load Group Members (without WebRTC) ────────────────────────────────

    private fun loadGroupMembers(displayName: String) {
        // Listen for member updates without initializing WebRTC
        viewModelScope.launch {
            signalingClient = SignalingClient(currentGroupId, myUserId)
            myJoinedAt = signalingClient!!.joinGroup(displayName)

            signalingClient!!.listenForMembers()
                .onEach { rawMembers ->
                    _members.value = rawMembers.map { data ->
                        val memberId = data["id"] as? String ?: ""
                        Member(
                            id         = memberId,
                            name       = data["name"] as? String ?: "Unknown",
                            isMuted    = data["isMuted"] as? Boolean ?: true,
                            isMe       = memberId == myUserId,
                            isSpeaking = _members.value.find { it.id == memberId }?.isSpeaking ?: false
                        )
                    }
                }.launchIn(viewModelScope)
        }
    }

    // ── Bluetooth Setup ───────────────────────────────────────────────────

    private fun initBluetooth() {
        bluetoothManager = BluetoothHeadsetManager(
            context = getApplication(),
            onHeadsetConnected = {
                _isBluetoothConnected.value = true
                // When headset connects mid-session, restart SCO and update audio routing
                bluetoothManager?.startSco()
                webRTCManager?.updateAudioRoute(bluetoothScoOn = true)
            },
            onHeadsetDisconnected = {
                _isBluetoothConnected.value = false
                // Fall back to speakerphone when headset disconnects
                webRTCManager?.updateAudioRoute(bluetoothScoOn = false)
            },
            onButtonPressed = { onBluetoothButtonPressed() }
        )
        bluetoothManager?.register()
    }

    // ── WebRTC Setup ──────────────────────────────────────────────────────

    private fun initWebRTC(displayName: String) {
        // Use existing signalingClient if already created in loadGroupMembers
        val client = signalingClient ?: SignalingClient(currentGroupId, myUserId)
        signalingClient = client

        val manager = WebRTCManager(
            context = getApplication(),
            signalingClient = client,
            scope = viewModelScope,
            onSpeakingStateChanged = { userId, isSpeaking ->
                _members.update { list ->
                    list.map { if (it.id == userId) it.copy(isSpeaking = isSpeaking) else it }
                }
            }
        )
        // Pass current BT SCO state so WebRTC audio routes correctly from the start
        manager.initialize(bluetoothScoOn = bluetoothManager?.isScoOn ?: false)
        webRTCManager = manager

        viewModelScope.launch {
            // Only call joinGroup if we haven't already (i.e., not called from loadGroupMembers)
            if (myJoinedAt == 0L) {
                myJoinedAt = client.joinGroup(displayName)
            }

            val existingMembers = client.getExistingMembers()
            existingMembers.forEach { manager.connectToPeer(it) }

            client.listenForNewMembers(myJoinedAt)
                .onEach { manager.connectToPeer(it) }
                .launchIn(viewModelScope)

            client.listenForMembers()
                .onEach { rawMembers ->
                    _members.value = rawMembers.map { data ->
                        val memberId = data["id"] as? String ?: ""
                        Member(
                            id         = memberId,
                            name       = data["name"] as? String ?: "Unknown",
                            isMuted    = data["isMuted"] as? Boolean ?: true,
                            isMe       = memberId == myUserId,
                            isSpeaking = _members.value.find { it.id == memberId }?.isSpeaking ?: false
                        )
                    }
                }.launchIn(viewModelScope)

            // Mic always on after connecting
            enableMic()
        }
    }

    // ── Mic ───────────────────────────────────────────────────────────────

    private fun enableMic() {
        viewModelScope.launch {
            _isMicOn.value = true
            webRTCManager?.setMicEnabled(true)
            signalingClient?.updateMuteState(isMuted = false)
            _intercomState.value = IntercomState.Transmitting
        }
    }

    private fun disableMic() {
        _isMicOn.value = false
        webRTCManager?.setMicEnabled(false)
    }

    // Bluetooth button press — mute/unmute temporarily
    fun onBluetoothButtonPressed() {
        viewModelScope.launch {
            val newMuted = _isMicOn.value
            _isMicOn.value = !newMuted
            webRTCManager?.setMicEnabled(!newMuted)
            signalingClient?.updateMuteState(isMuted = newMuted)
            _intercomState.value =
                if (!newMuted) IntercomState.Transmitting else IntercomState.Listening
        }
    }

    fun setBluetoothConnected(connected: Boolean) {
        _isBluetoothConnected.value = connected
    }

    // ── Leave ─────────────────────────────────────────────────────────────

    fun leaveGroup() {
        viewModelScope.launch {
            try {
                disableMic()
                signalingClient?.leaveGroup()
                signalingClient?.cleanup()
                webRTCManager?.release()
                bluetoothManager?.unregister()
                signalingClient  = null
                webRTCManager    = null
                bluetoothManager = null
                _intercomState.value = IntercomState.Idle
                _members.value = emptyList()
                _isMicOn.value = false
                _uiEvents.emit(UiEvent.NavigateBack)
            } catch (_: Exception) {}
        }
    }

    override fun onCleared() {
        super.onCleared()
        webRTCManager?.release()
        signalingClient?.cleanup()
        bluetoothManager?.unregister()
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private fun generateCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..3).map { chars.random() }.joinToString("") + "-" +
                (1..3).map { chars.random() }.joinToString("")
    }
}