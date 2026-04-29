package com.intercom.app.utils

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

class BluetoothHeadsetManager(
    private val context: Context,
    private val onHeadsetConnected: () -> Unit,
    private val onHeadsetDisconnected: () -> Unit,
    private val onButtonPressed: () -> Unit
) {
    companion object {
        private const val TAG = "BluetoothHeadset"
        private const val SCO_RETRY_DELAY_MS = 500L
        private const val SCO_MAX_RETRIES = 5
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothAdapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    private var bluetoothHeadset: BluetoothHeadset? = null
    private val handler = Handler(Looper.getMainLooper())
    private var scoRetryCount = 0

    var isHeadsetConnected = false
        private set
    var isScoOn = false
        private set

    // ── Bluetooth Profile Listener ────────────────────────────────────────

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HEADSET) {
                bluetoothHeadset = proxy as BluetoothHeadset
                val connected = bluetoothHeadset?.connectedDevices?.isNotEmpty() == true
                if (connected) {
                    Log.d(TAG, "Headset already connected on service bind")
                    isHeadsetConnected = true
                    startSco()
                    onHeadsetConnected()
                }
            }
        }
        override fun onServiceDisconnected(profile: Int) {
            bluetoothHeadset = null
        }
    }

    // ── Broadcast Receiver ────────────────────────────────────────────────

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {

                // Headset physically connected / disconnected
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED
                    )
                    when (state) {
                        BluetoothProfile.STATE_CONNECTED -> {
                            Log.d(TAG, "Headset connected")
                            isHeadsetConnected = true
                            startSco()
                            onHeadsetConnected()
                        }
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            Log.d(TAG, "Headset disconnected")
                            isHeadsetConnected = false
                            isScoOn = false
                            routeToSpeaker()
                            onHeadsetDisconnected()
                        }
                    }
                }

                // SCO connection state — this is what actually enables mic+earpiece on BT
                AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                    val state = intent.getIntExtra(
                        AudioManager.EXTRA_SCO_AUDIO_STATE,
                        AudioManager.SCO_AUDIO_STATE_ERROR
                    )
                    when (state) {
                        AudioManager.SCO_AUDIO_STATE_CONNECTED -> {
                            Log.d(TAG, "SCO connected — BT mic+audio active")
                            isScoOn = true
                            scoRetryCount = 0
                            audioManager.isBluetoothScoOn = true
                            // Do NOT force speaker when SCO is active — BT headset handles output
                            audioManager.isSpeakerphoneOn = false
                        }
                        AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> {
                            Log.d(TAG, "SCO disconnected")
                            isScoOn = false
                            audioManager.isBluetoothScoOn = false
                            if (isHeadsetConnected) {
                                // SCO dropped but headset still connected — retry
                                retrySco()
                            } else {
                                // Headset gone — fall back to speaker
                                routeToSpeaker()
                            }
                        }
                        AudioManager.SCO_AUDIO_STATE_ERROR -> {
                            Log.w(TAG, "SCO error — retrying")
                            retrySco()
                        }
                    }
                }

                // Helmet/headset play-pause button → toggle mic
                Intent.ACTION_MEDIA_BUTTON -> {
                    val keyEvent: android.view.KeyEvent? =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(
                                Intent.EXTRA_KEY_EVENT,
                                android.view.KeyEvent::class.java
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        }
                    if (keyEvent?.action == android.view.KeyEvent.ACTION_DOWN) {
                        when (keyEvent.keyCode) {
                            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            android.view.KeyEvent.KEYCODE_HEADSETHOOK -> {
                                Log.d(TAG, "Headset button pressed")
                                onButtonPressed()
                                abortBroadcast()
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Public API ────────────────────────────────────────────────────────

    fun register() {
        try {
            Log.d(TAG, "Registering Bluetooth Headset Manager...")
            // Bind to BT headset profile
            bluetoothAdapter?.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET)
            Log.d(TAG, "BT profile proxy obtained")

            val filter = IntentFilter().apply {
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                addAction(Intent.ACTION_MEDIA_BUTTON)
                priority = IntentFilter.SYSTEM_HIGH_PRIORITY
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            Log.d(TAG, "BT broadcast receiver registered")

            // Check if headset is already connected when we register
            val alreadyConnected = audioManager.isBluetoothA2dpOn ||
                    audioManager.isBluetoothScoAvailableOffCall
            if (alreadyConnected) {
                Log.d(TAG, "Headset already connected at register time")
                isHeadsetConnected = true
                startSco()
                onHeadsetConnected()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error registering Bluetooth manager: ${e.message}", e)
            throw RuntimeException("Bluetooth initialization failed: ${e.message}", e)
        }
    }

    fun unregister() {
        handler.removeCallbacksAndMessages(null)
        stopSco()
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        try {
            bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HEADSET, bluetoothHeadset)
        } catch (_: Exception) {}
        bluetoothHeadset = null
    }

    // ── SCO Management ────────────────────────────────────────────────────

    /**
     * SCO = Synchronous Connection Oriented
     * This is the Bluetooth audio profile that enables BOTH mic input
     * AND audio output through the headset simultaneously.
     * Must be started BEFORE WebRTC captures audio, otherwise Android
     * captures from phone mic and outputs to phone speaker.
     */
    fun startSco() {
        if (isScoOn) return
        Log.d(TAG, "Starting SCO (attempt ${scoRetryCount + 1})")
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.startBluetoothSco()
    }

    private fun stopSco() {
        isScoOn = false
        audioManager.stopBluetoothSco()
        audioManager.isBluetoothScoOn = false
    }

    private fun retrySco() {
        if (scoRetryCount >= SCO_MAX_RETRIES) {
            Log.w(TAG, "SCO max retries reached — falling back to speaker")
            routeToSpeaker()
            return
        }
        scoRetryCount++
        handler.postDelayed({
            if (isHeadsetConnected && !isScoOn) {
                startSco()
            }
        }, SCO_RETRY_DELAY_MS * scoRetryCount)
    }

    private fun routeToSpeaker() {
        audioManager.isSpeakerphoneOn = true
        audioManager.isBluetoothScoOn = false
    }
}