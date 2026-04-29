package com.intercom.app.webrtc

import android.content.Context
import android.media.AudioManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.webrtc.*
import org.webrtc.audio.*

class WebRTCManager(
    private val context: Context,
    private val signalingClient: SignalingClient,
    private val scope: CoroutineScope,
    private val onSpeakingStateChanged: (userId: String, isSpeaking: Boolean) -> Unit
) {
    companion object {
        private const val TAG = "WebRTCManager"
    }
    
    private lateinit var peerConnectionFactory: PeerConnectionFactory
    private val peerConnections = mutableMapOf<String, PeerConnection>()
    private var audioSource: AudioSource? = null
    private val localAudioTracks = mutableMapOf<String, AudioTrack>()
    private var isMicEnabled = false
    private var trackIdCounter = 0

    private val iceServers = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
    )

    fun initialize(bluetoothScoOn: Boolean = false) {
        try {
            Log.d(TAG, "Initializing WebRTC (bluetoothScoOn=$bluetoothScoOn)")
            
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            // Only force speakerphone if no BT SCO — if SCO is active, BT headset handles output
            if (!bluetoothScoOn) {
                audioManager.isSpeakerphoneOn = true
                Log.d(TAG, "Speakerphone enabled (no BT SCO)")
            } else {
                Log.d(TAG, "Using Bluetooth SCO for audio routing")
            }

            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            Log.d(TAG, "PeerConnectionFactory initialized")

            val audioDeviceModule = JavaAudioDeviceModule.builder(context)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()
            Log.d(TAG, "Audio device module created")

            peerConnectionFactory = PeerConnectionFactory.builder()
                .setOptions(PeerConnectionFactory.Options())
                .setAudioDeviceModule(audioDeviceModule)
                .createPeerConnectionFactory()
            Log.d(TAG, "PeerConnectionFactory created")

            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            }
            audioSource = peerConnectionFactory.createAudioSource(audioConstraints)
            Log.d(TAG, "Audio source created - WebRTC initialization complete")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize WebRTC: ${e.message}", e)
            throw RuntimeException("WebRTC initialization failed: ${e.message}", e)
        }
    }
    
    fun connectToPeer(remoteUserId: String) {
        if (peerConnections.containsKey(remoteUserId)) return
        val pc = createPeerConnection(remoteUserId) ?: return
        if (signalingClient.isCaller(remoteUserId)) {
            createAndSendOffer(pc, remoteUserId)
            listenForAnswer(pc, remoteUserId)
        } else {
            listenForOfferAndAnswer(pc, remoteUserId)
        }
        listenForIceCandidates(pc, remoteUserId)
    }

    private fun createAndSendOffer(pc: PeerConnection, remoteUserId: String) {
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) {
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        scope.launch { signalingClient.sendOffer(remoteUserId, sdp.description) }
                    }
                }, sdp)
            }
            override fun onCreateFailure(e: String?) {}
            override fun onSetSuccess() {}
            override fun onSetFailure(e: String?) {}
        }, MediaConstraints())
    }

    private fun listenForAnswer(pc: PeerConnection, remoteUserId: String) {
        signalingClient.listenForAnswer(remoteUserId)
            .onEach { sdp ->
                if (pc.remoteDescription == null) {
                    pc.setRemoteDescription(
                        SimpleSdpObserver(),
                        SessionDescription(SessionDescription.Type.ANSWER, sdp)
                    )
                }
            }.launchIn(scope)
    }

    private fun listenForOfferAndAnswer(pc: PeerConnection, remoteUserId: String) {
        signalingClient.listenForOffer(remoteUserId)
            .onEach { sdp ->
                if (pc.remoteDescription == null) {
                    pc.setRemoteDescription(
                        SimpleSdpObserver(),
                        SessionDescription(SessionDescription.Type.OFFER, sdp)
                    )
                    pc.createAnswer(object : SdpObserver {
                        override fun onCreateSuccess(answerSdp: SessionDescription) {
                            pc.setLocalDescription(object : SimpleSdpObserver() {
                                override fun onSetSuccess() {
                                    scope.launch {
                                        signalingClient.sendAnswer(remoteUserId, answerSdp.description)
                                    }
                                }
                            }, answerSdp)
                        }
                        override fun onCreateFailure(e: String?) {}
                        override fun onSetSuccess() {}
                        override fun onSetFailure(e: String?) {}
                    }, MediaConstraints())
                }
            }.launchIn(scope)
    }

    private fun listenForIceCandidates(pc: PeerConnection, remoteUserId: String) {
        signalingClient.listenForIceCandidates(remoteUserId)
            .onEach { data ->
                val candidate = IceCandidate(
                    data["sdpMid"] as? String ?: return@onEach,
                    (data["sdpMLineIndex"] as? Long)?.toInt() ?: 0,
                    data["sdp"] as? String ?: return@onEach
                )
                pc.addIceCandidate(candidate)
            }.launchIn(scope)
    }

    private fun createPeerConnection(remoteUserId: String): PeerConnection? {
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics             = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType        = PeerConnection.IceTransportsType.ALL
            bundlePolicy             = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy            = PeerConnection.RtcpMuxPolicy.REQUIRE
        }

        val observer = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                scope.launch {
                    signalingClient.sendIceCandidate(
                        remoteUserId,
                        mapOf(
                            "sdpMid"        to candidate.sdpMid,
                            "sdpMLineIndex" to candidate.sdpMLineIndex.toLong(),
                            "sdp"           to candidate.sdp
                        )
                    )
                }
            }
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                onSpeakingStateChanged(
                    remoteUserId,
                    state == PeerConnection.PeerConnectionState.CONNECTED
                )
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                transceiver.receiver.track()?.setEnabled(true)
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
        }

        val pc = peerConnectionFactory.createPeerConnection(config, observer) ?: return null

        // Create a unique AudioTrack per PeerConnection from the shared AudioSource
        val uniqueTrackId = "audio_${remoteUserId}_${trackIdCounter++}"
        val track = peerConnectionFactory.createAudioTrack(uniqueTrackId, audioSource)
        track.setEnabled(isMicEnabled)
        localAudioTracks[remoteUserId] = track
        pc.addTrack(track, listOf("stream_$uniqueTrackId"))

        peerConnections[remoteUserId] = pc
        return pc
    }

    fun setMicEnabled(enabled: Boolean) {
        isMicEnabled = enabled
        localAudioTracks.values.forEach { it.setEnabled(enabled) }
    }

    fun isMicEnabled() = isMicEnabled

    /** Called when BT headset connects/disconnects mid-session to reroute audio */
    fun updateAudioRoute(bluetoothScoOn: Boolean) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = !bluetoothScoOn
        audioManager.isBluetoothScoOn = bluetoothScoOn
    }

    fun disconnectPeer(remoteUserId: String) {
        peerConnections[remoteUserId]?.close()
        peerConnections.remove(remoteUserId)
        localAudioTracks[remoteUserId]?.dispose()
        localAudioTracks.remove(remoteUserId)
    }

    fun release() {
        peerConnections.values.forEach { it.close() }
        peerConnections.clear()
        localAudioTracks.values.forEach { it.dispose() }
        localAudioTracks.clear()
        audioSource?.dispose()
        audioSource = null
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.isSpeakerphoneOn = false
        audioManager.mode = AudioManager.MODE_NORMAL
    }
}

open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(p0: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(p0: String?) {}
    override fun onSetFailure(p0: String?) {}
}