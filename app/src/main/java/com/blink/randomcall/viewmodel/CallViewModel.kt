package com.blink.randomcall.viewmodel

import android.app.Application
import android.view.SurfaceView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.blink.randomcall.BuildConfig
import com.blink.randomcall.billing.SubscriptionBalances
import com.blink.randomcall.billing.SubscriptionPack
import com.blink.randomcall.billing.SubscriptionStore
import com.blink.randomcall.face.FacePresenceMonitor
import com.blink.randomcall.location.DeviceLocation
import com.blink.randomcall.location.DeviceLocationProvider
import com.blink.randomcall.model.InterestPreference
import com.blink.randomcall.model.UserGender
import com.blink.randomcall.signaling.PeerProfile
import com.blink.randomcall.signaling.SignalingClient
import com.blink.randomcall.webrtc.WebRtcClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection
import org.webrtc.SurfaceViewRenderer

enum class CallPhase {
    Idle,
    Connecting,
    Searching,
    ConnectingPeer,
    InCall,
    PeerLeft,
    Error
}

enum class PaywallReason {
    Preference,
    HideVideo
}

data class CallUiState(
    val phase: CallPhase = CallPhase.Idle,
    val statusMessage: String = "Meet someone new in a blink.",
    val micOn: Boolean = true,
    val camOn: Boolean = true,
    val remoteConnected: Boolean = false,
    val myGender: UserGender? = null,
    val peerGender: UserGender? = null,
    val peerCountry: String? = null,
    val canDisconnect: Boolean = true,
    val disconnectLockSeconds: Int = 0,
    val faceVisible: Boolean = true,
    val faceRequired: Boolean = true,
    val canHideVideo: Boolean = false,
    val balances: SubscriptionBalances = SubscriptionBalances(),
    val paywall: PaywallReason? = null,
    val error: String? = null
)

class CallViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private val locationProvider = DeviceLocationProvider(application)
    private val subscriptions = SubscriptionStore(application)
    private var signaling: SignalingClient? = null
    private var webRtc: WebRtcClient? = null
    private var isOfferer = false
    private var mediaStarted = false
    private var selectedGender: UserGender? = null
    private var selectedInterest: InterestPreference = InterestPreference.Anyone
    private var selectedLocation: DeviceLocation? = null
    private var preferenceCreditConsumed = false
    private var hideCreditConsumed = false
    private var callConnectedAtMs = 0L
    private var disconnectTicker: Job? = null
    private var faceMonitor: FacePresenceMonitor? = null
    private var localSurface: SurfaceViewRenderer? = null

    init {
        viewModelScope.launch {
            subscriptions.balances.collect { balances ->
                _uiState.update {
                    it.copy(
                        balances = balances,
                        canHideVideo = balances.hideVideoCredits > 0 || hideCreditConsumed
                    )
                }
            }
        }
    }

    private val signalingListener = object : SignalingClient.Listener {
        override fun onConnected() {
            _uiState.update {
                it.copy(phase = CallPhase.Searching, statusMessage = "Looking for someone…")
            }
            signaling?.findMatch()
        }

        override fun onDisconnected() {
            if (_uiState.value.phase != CallPhase.Idle) {
                _uiState.update {
                    it.copy(
                        phase = CallPhase.Error,
                        statusMessage = "Disconnected from matchmaking",
                        error = "Connection lost"
                    )
                }
            }
        }

        override fun onWaiting() {
            _uiState.update {
                it.copy(phase = CallPhase.Searching, statusMessage = "Waiting for a match…")
            }
        }

        override fun onMatched(
            roomId: String,
            isOfferer: Boolean,
            peerId: String,
            peer: PeerProfile?
        ) {
            this@CallViewModel.isOfferer = isOfferer
            if (
                selectedInterest.requiresPreferencePack &&
                !preferenceCreditConsumed
            ) {
                if (subscriptions.consumePreferenceCredit()) {
                    preferenceCreditConsumed = true
                }
            }
            callConnectedAtMs = System.currentTimeMillis()
            startDisconnectLockTicker()
            _uiState.update {
                it.copy(
                    phase = CallPhase.ConnectingPeer,
                    statusMessage = "Match found — connecting…",
                    remoteConnected = false,
                    peerGender = peer?.gender,
                    peerCountry = peer?.country,
                    canDisconnect = false,
                    disconnectLockSeconds = 5
                )
            }
            ensurePeerConnection()
            if (isOfferer) {
                webRtc?.createOffer()
            }
        }

        override fun onOffer(sdp: String) {
            ensurePeerConnection()
            webRtc?.handleRemoteOffer(sdp)
        }

        override fun onAnswer(sdp: String) {
            webRtc?.handleRemoteAnswer(sdp)
        }

        override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
            webRtc?.addIceCandidate(candidate, sdpMid, sdpMLineIndex)
        }

        override fun onPeerLeft() {
            stopDisconnectLockTicker()
            stopFaceMonitor()
            webRtc?.closePeerConnection()
            preferenceCreditConsumed = false
            hideCreditConsumed = false
            _uiState.update {
                it.copy(
                    phase = CallPhase.PeerLeft,
                    statusMessage = "They left. Finding someone new…",
                    remoteConnected = false,
                    peerGender = null,
                    peerCountry = null,
                    canDisconnect = true,
                    disconnectLockSeconds = 0,
                    camOn = true,
                    canHideVideo = subscriptions.balances.value.hideVideoCredits > 0
                )
            }
            webRtc?.setCameraEnabled(true)
            maybeStartFaceMonitor()
            signaling?.findMatch()
        }

        override fun onLeaveBlocked(waitMs: Long) {
            val seconds = ((waitMs + 999) / 1000).toInt().coerceAtLeast(1)
            _uiState.update {
                it.copy(
                    statusMessage = "Stay for ${seconds}s more before leaving",
                    canDisconnect = false,
                    disconnectLockSeconds = seconds
                )
            }
        }

        override fun onError(message: String) {
            _uiState.update {
                it.copy(phase = CallPhase.Error, statusMessage = message, error = message)
            }
        }
    }

    private val webRtcListener = object : WebRtcClient.Listener {
        override fun onLocalOffer(sdp: String) {
            signaling?.sendOffer(sdp)
        }

        override fun onLocalAnswer(sdp: String) {
            signaling?.sendAnswer(sdp)
        }

        override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
            signaling?.sendIceCandidate(candidate, sdpMid, sdpMLineIndex)
        }

        override fun onRemoteStreamAdded() {
            markInCall()
        }

        override fun onConnectionStateChanged(state: PeerConnection.PeerConnectionState) {
            when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> markInCall()
                PeerConnection.PeerConnectionState.FAILED,
                PeerConnection.PeerConnectionState.DISCONNECTED -> {
                    if (_uiState.value.phase == CallPhase.InCall) {
                        _uiState.update { it.copy(statusMessage = "Connection unstable…") }
                    }
                }
                else -> Unit
            }
        }

        override fun onError(message: String) {
            _uiState.update {
                it.copy(phase = CallPhase.Error, statusMessage = message, error = message)
            }
        }
    }

    fun bindRenderers(local: SurfaceViewRenderer, remote: SurfaceViewRenderer) {
        if (webRtc == null) {
            webRtc = WebRtcClient(getApplication(), webRtcListener)
            mediaStarted = false
        }
        localSurface = local
        webRtc?.attachRenderers(local, remote)
        if (!mediaStarted) {
            webRtc?.startLocalMedia(getApplication())
            mediaStarted = true
            webRtc?.setCameraEnabled(true)
            _uiState.update { it.copy(camOn = true) }
        }
        maybeStartFaceMonitor()
    }

    fun startMatching(
        gender: UserGender,
        interest: InterestPreference,
        serverUrl: String = BuildConfig.SIGNALING_URL
    ) {
        viewModelScope.launch {
            if (interest.requiresPreferencePack && !subscriptions.canUsePreferenceFilter()) {
                _uiState.update { it.copy(paywall = PaywallReason.Preference) }
                return@launch
            }

            selectedGender = gender
            selectedInterest = interest
            preferenceCreditConsumed = false
            hideCreditConsumed = false

            val faceRequired = !subscriptions.canHideVideo()
            _uiState.update {
                it.copy(
                    phase = CallPhase.Connecting,
                    statusMessage = "Getting your location…",
                    myGender = gender,
                    peerGender = null,
                    peerCountry = null,
                    faceRequired = faceRequired,
                    faceVisible = true,
                    camOn = true,
                    canHideVideo = subscriptions.canHideVideo(),
                    error = null,
                    paywall = null
                )
            }

            selectedLocation = locationProvider.currentLocation()
            if (selectedLocation == null) {
                _uiState.update {
                    it.copy(
                        phase = CallPhase.Error,
                        statusMessage = "Couldn't detect your country. Enable GPS and try again.",
                        error = "Location unavailable"
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(statusMessage = "Connecting to Blink…") }
            if (webRtc == null) {
                webRtc = WebRtcClient(getApplication(), webRtcListener)
            }
            signaling?.disconnect()
            signaling = SignalingClient(serverUrl, signalingListener).also { client ->
                client.setProfile(gender, interest, selectedLocation)
                client.connect()
            }
        }
    }

    fun purchase(pack: SubscriptionPack) {
        subscriptions.purchase(pack)
        _uiState.update {
            it.copy(
                paywall = null,
                canHideVideo = subscriptions.canHideVideo() || hideCreditConsumed,
                faceRequired = !subscriptions.canHideVideo() && !hideCreditConsumed
            )
        }
    }

    fun dismissPaywall() {
        _uiState.update { it.copy(paywall = null) }
    }

    fun nextPartner() {
        if (!ensureCanDisconnect()) return
        stopDisconnectLockTicker()
        stopFaceMonitor()
        webRtc?.closePeerConnection()
        preferenceCreditConsumed = false
        hideCreditConsumed = false
        webRtc?.setCameraEnabled(true)
        _uiState.update {
            it.copy(
                phase = CallPhase.Searching,
                statusMessage = "Skipping… finding someone new",
                remoteConnected = false,
                peerGender = null,
                peerCountry = null,
                canDisconnect = true,
                disconnectLockSeconds = 0,
                camOn = true,
                faceRequired = !subscriptions.canHideVideo(),
                canHideVideo = subscriptions.canHideVideo()
            )
        }
        maybeStartFaceMonitor()
        signaling?.next()
    }

    fun endCall() {
        if (_uiState.value.phase == CallPhase.InCall ||
            _uiState.value.phase == CallPhase.ConnectingPeer
        ) {
            if (!ensureCanDisconnect()) return
        }
        stopDisconnectLockTicker()
        stopFaceMonitor()
        signaling?.leave()
        signaling?.disconnect()
        signaling = null
        webRtc?.closePeerConnection()
        preferenceCreditConsumed = false
        hideCreditConsumed = false
        _uiState.update {
            CallUiState(
                phase = CallPhase.Idle,
                statusMessage = "Meet someone new in a blink.",
                micOn = it.micOn,
                camOn = true,
                myGender = selectedGender,
                balances = subscriptions.balances.value,
                canHideVideo = subscriptions.canHideVideo()
            )
        }
    }

    fun toggleMic() {
        val on = webRtc?.toggleMic() ?: return
        _uiState.update { it.copy(micOn = on) }
    }

    fun toggleCamera() {
        val currentlyOn = _uiState.value.camOn
        if (currentlyOn) {
            // Turning camera off requires hide-video credits
            if (!hideCreditConsumed) {
                if (!subscriptions.canHideVideo()) {
                    _uiState.update { it.copy(paywall = PaywallReason.HideVideo) }
                    return
                }
                if (!subscriptions.consumeHideVideoCredit()) {
                    _uiState.update { it.copy(paywall = PaywallReason.HideVideo) }
                    return
                }
                hideCreditConsumed = true
            }
            webRtc?.setCameraEnabled(false)
            stopFaceMonitor()
            _uiState.update {
                it.copy(
                    camOn = false,
                    faceRequired = false,
                    canHideVideo = true
                )
            }
        } else {
            webRtc?.setCameraEnabled(true)
            _uiState.update {
                it.copy(
                    camOn = true,
                    faceRequired = !hideCreditConsumed && !subscriptions.canHideVideo()
                )
            }
            maybeStartFaceMonitor()
        }
    }

    fun switchCamera() {
        webRtc?.switchCamera()
    }

    private fun markInCall() {
        if (callConnectedAtMs == 0L) {
            callConnectedAtMs = System.currentTimeMillis()
            startDisconnectLockTicker()
        }
        _uiState.update {
            it.copy(
                phase = CallPhase.InCall,
                statusMessage = "You're live",
                remoteConnected = true
            )
        }
    }

    private fun ensureCanDisconnect(): Boolean {
        val remaining = (MIN_CALL_MS - (System.currentTimeMillis() - callConnectedAtMs))
            .coerceAtLeast(0L)
        if (callConnectedAtMs > 0L && remaining > 0L) {
            val seconds = ((remaining + 999) / 1000).toInt().coerceAtLeast(1)
            _uiState.update {
                it.copy(
                    statusMessage = "Stay for ${seconds}s more before leaving",
                    canDisconnect = false,
                    disconnectLockSeconds = seconds
                )
            }
            return false
        }
        return true
    }

    private fun startDisconnectLockTicker() {
        disconnectTicker?.cancel()
        disconnectTicker = viewModelScope.launch {
            while (isActive) {
                val remaining = (MIN_CALL_MS - (System.currentTimeMillis() - callConnectedAtMs))
                    .coerceAtLeast(0L)
                val seconds = ((remaining + 999) / 1000).toInt()
                _uiState.update {
                    it.copy(
                        canDisconnect = remaining <= 0L,
                        disconnectLockSeconds = seconds
                    )
                }
                if (remaining <= 0L) break
                delay(250)
            }
        }
    }

    private fun stopDisconnectLockTicker() {
        disconnectTicker?.cancel()
        disconnectTicker = null
        callConnectedAtMs = 0L
    }

    private fun maybeStartFaceMonitor() {
        val local = localSurface
        val requireFace = _uiState.value.faceRequired && _uiState.value.camOn
        if (!requireFace || local == null) {
            stopFaceMonitor()
            return
        }
        if (faceMonitor != null) return
        faceMonitor = FacePresenceMonitor { visible ->
            _uiState.update { state ->
                val message = if (!visible && state.faceRequired) {
                    "Show your face on camera"
                } else if (visible && state.statusMessage == "Show your face on camera") {
                    if (state.phase == CallPhase.InCall) "You're live" else state.statusMessage
                } else {
                    state.statusMessage
                }
                state.copy(faceVisible = visible, statusMessage = message)
            }
        }.also { monitor ->
            monitor.start(local as SurfaceView)
        }
    }

    private fun stopFaceMonitor() {
        faceMonitor?.stop()
        faceMonitor = null
    }

    private fun ensurePeerConnection() {
        webRtc?.createPeerConnection()
    }

    override fun onCleared() {
        stopDisconnectLockTicker()
        faceMonitor?.release()
        faceMonitor = null
        signaling?.disconnect()
        webRtc?.release()
        signaling = null
        webRtc = null
        super.onCleared()
    }

    companion object {
        private const val MIN_CALL_MS = 5_000L
    }
}
