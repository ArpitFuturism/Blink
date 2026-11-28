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
import com.blink.randomcall.safety.AgeAssuranceStore
import com.blink.randomcall.safety.BlockStore
import com.blink.randomcall.safety.HarassmentMonitor
import com.blink.randomcall.safety.NuditySafetyMonitor
import com.blink.randomcall.safety.ReportReason
import com.blink.randomcall.safety.UserIdentityStore
import com.blink.randomcall.signaling.PeerProfile
import com.blink.randomcall.signaling.SignalingClient
import com.blink.randomcall.webrtc.WebRtcClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    val ageVerified: Boolean = false,
    val ageError: String? = null,
    val phase: CallPhase = CallPhase.Idle,
    val statusMessage: String = "Meet someone new in a blink.",
    val micOn: Boolean = true,
    val camOn: Boolean = true,
    val remoteConnected: Boolean = false,
    val myGender: UserGender? = null,
    val peerUserId: String? = null,
    val peerGender: UserGender? = null,
    val peerCountry: String? = null,
    val faceVisible: Boolean = true,
    val faceRequired: Boolean = true,
    val canHideVideo: Boolean = false,
    val balances: SubscriptionBalances = SubscriptionBalances(),
    val paywall: PaywallReason? = null,
    val showReportDialog: Boolean = false,
    val captureWarning: String? = null,
    val banned: Boolean = false,
    val error: String? = null
)

class CallViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        CallUiState(ageVerified = AgeAssuranceStore(application).isAdultVerified())
    )
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private val locationProvider = DeviceLocationProvider(application)
    private val subscriptions = SubscriptionStore(application)
    private val ageStore = AgeAssuranceStore(application)
    private val identityStore = UserIdentityStore(application)
    private val blockStore = BlockStore(application)

    private var signaling: SignalingClient? = null
    private var webRtc: WebRtcClient? = null
    private var isOfferer = false
    private var mediaStarted = false
    private var selectedGender: UserGender? = null
    private var selectedInterest: InterestPreference = InterestPreference.Anyone
    private var selectedLocation: DeviceLocation? = null
    private var preferenceCreditConsumed = false
    private var hideCreditConsumed = false
    private var faceMonitor: FacePresenceMonitor? = null
    private var nudityMonitor: NuditySafetyMonitor? = null
    private var harassmentMonitor: HarassmentMonitor? = null
    private var localSurface: SurfaceViewRenderer? = null
    private var remoteSurface: SurfaceViewRenderer? = null
    private var currentPeerUserId: String? = null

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

    fun submitAgeAssurance(year: Int, month: Int, day: Int, attested: Boolean) {
        val result = ageStore.submit(year, month, day, attested)
        result.onSuccess {
            _uiState.update { it.copy(ageVerified = true, ageError = null) }
        }.onFailure { err ->
            _uiState.update {
                it.copy(ageVerified = false, ageError = err.message ?: "Age verification failed")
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
            if (_uiState.value.phase != CallPhase.Idle && !_uiState.value.banned) {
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
            val peerUserId = peer?.userId
            if (peerUserId != null && blockStore.isBlocked(peerUserId)) {
                signaling?.next()
                return
            }
            this@CallViewModel.isOfferer = isOfferer
            currentPeerUserId = peerUserId
            if (selectedInterest.requiresPreferencePack && !preferenceCreditConsumed) {
                if (subscriptions.consumePreferenceCredit()) {
                    preferenceCreditConsumed = true
                }
            }
            _uiState.update {
                it.copy(
                    phase = CallPhase.ConnectingPeer,
                    statusMessage = "Match found — connecting…",
                    remoteConnected = false,
                    peerUserId = peerUserId,
                    peerGender = peer?.gender,
                    peerCountry = peer?.country
                )
            }
            ensurePeerConnection()
            startSafetyMonitors()
            if (isOfferer) webRtc?.createOffer()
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
            stopSafetyMonitors()
            webRtc?.closePeerConnection()
            preferenceCreditConsumed = false
            hideCreditConsumed = false
            currentPeerUserId = null
            _uiState.update {
                it.copy(
                    phase = CallPhase.PeerLeft,
                    statusMessage = "They left. Finding someone new…",
                    remoteConnected = false,
                    peerUserId = null,
                    peerGender = null,
                    peerCountry = null,
                    camOn = true,
                    canHideVideo = subscriptions.balances.value.hideVideoCredits > 0
                )
            }
            webRtc?.setCameraEnabled(true)
            maybeStartFaceMonitor()
            signaling?.findMatch()
        }

        override fun onBanned(reason: String) {
            stopSafetyMonitors()
            signaling?.disconnect()
            signaling = null
            webRtc?.closePeerConnection()
            _uiState.update {
                it.copy(
                    banned = true,
                    phase = CallPhase.Error,
                    statusMessage = "Account banned",
                    error = reason
                )
            }
        }

        override fun onSafetyAction(message: String) {
            instantDisconnect(message)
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
        remoteSurface = remote
        webRtc?.attachRenderers(local, remote)
        if (!mediaStarted) {
            webRtc?.startLocalMedia(getApplication())
            mediaStarted = true
            webRtc?.setCameraEnabled(true)
            _uiState.update { it.copy(camOn = true) }
        }
        maybeStartFaceMonitor()
        startSafetyMonitors()
    }

    fun startMatching(
        gender: UserGender,
        interest: InterestPreference,
        serverUrl: String = BuildConfig.SIGNALING_URL
    ) {
        viewModelScope.launch {
            if (!ageStore.isAdultVerified()) {
                _uiState.update {
                    it.copy(ageVerified = false, ageError = "Age assurance required (18+).")
                }
                return@launch
            }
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
                    peerUserId = null,
                    peerGender = null,
                    peerCountry = null,
                    faceRequired = faceRequired,
                    faceVisible = true,
                    camOn = true,
                    canHideVideo = subscriptions.canHideVideo(),
                    error = null,
                    paywall = null,
                    captureWarning = null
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
                client.setIdentity(
                    userId = identityStore.userId,
                    ageVerified = true,
                    blockedIds = blockStore.blockedIds()
                )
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

    fun openReportDialog() {
        _uiState.update { it.copy(showReportDialog = true) }
    }

    fun dismissReportDialog() {
        _uiState.update { it.copy(showReportDialog = false) }
    }

    fun reportPeer(reason: ReportReason) {
        val peerId = currentPeerUserId
        if (peerId != null) {
            signaling?.reportUser(peerId, reason)
        }
        _uiState.update { it.copy(showReportDialog = false) }
        instantDisconnect("Reported. Thanks — our moderation team will review.")
    }

    fun blockPeer() {
        val peerId = currentPeerUserId
        if (peerId != null) {
            blockStore.block(peerId)
            signaling?.blockUser(peerId)
        }
        instantDisconnect("User blocked. You won’t be matched again.")
    }

    fun nextPartner() {
        stopSafetyMonitors()
        webRtc?.closePeerConnection()
        preferenceCreditConsumed = false
        hideCreditConsumed = false
        currentPeerUserId = null
        webRtc?.setCameraEnabled(true)
        _uiState.update {
            it.copy(
                phase = CallPhase.Searching,
                statusMessage = "Skipping… finding someone new",
                remoteConnected = false,
                peerUserId = null,
                peerGender = null,
                peerCountry = null,
                camOn = true,
                faceRequired = !subscriptions.canHideVideo(),
                canHideVideo = subscriptions.canHideVideo()
            )
        }
        maybeStartFaceMonitor()
        signaling?.next()
    }

    fun endCall() {
        instantDisconnect(null)
    }

    fun instantDisconnect(statusMessage: String? = null) {
        stopSafetyMonitors()
        signaling?.instantDisconnect()
        signaling?.leave()
        signaling?.disconnect()
        signaling = null
        webRtc?.closePeerConnection()
        preferenceCreditConsumed = false
        hideCreditConsumed = false
        currentPeerUserId = null
        _uiState.update {
            CallUiState(
                ageVerified = true,
                phase = CallPhase.Idle,
                statusMessage = statusMessage ?: "Meet someone new in a blink.",
                micOn = it.micOn,
                camOn = true,
                myGender = selectedGender,
                balances = subscriptions.balances.value,
                canHideVideo = subscriptions.canHideVideo()
            )
        }
    }

    fun onScreenCaptureAttempt() {
        _uiState.update {
            it.copy(captureWarning = "Screenshot/recording blocked. Capture requires mutual consent.")
        }
        signaling?.safetyAlert("screen_capture", 1f)
        instantDisconnect("Call ended — screen capture is not allowed without consent.")
    }

    fun dismissCaptureWarning() {
        _uiState.update { it.copy(captureWarning = null) }
    }

    fun toggleMic() {
        val on = webRtc?.toggleMic() ?: return
        _uiState.update { it.copy(micOn = on) }
    }

    fun toggleCamera() {
        val currentlyOn = _uiState.value.camOn
        if (currentlyOn) {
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
            stopNudityMonitor()
            _uiState.update {
                it.copy(camOn = false, faceRequired = false, canHideVideo = true)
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
            startSafetyMonitors()
        }
    }

    fun switchCamera() {
        webRtc?.switchCamera()
    }

    private fun markInCall() {
        _uiState.update {
            it.copy(
                phase = CallPhase.InCall,
                statusMessage = "You're live",
                remoteConnected = true
            )
        }
        startSafetyMonitors()
    }

    private fun startSafetyMonitors() {
        maybeStartFaceMonitor()
        val remote = remoteSurface
        if (remote != null && nudityMonitor == null &&
            (_uiState.value.phase == CallPhase.InCall ||
                _uiState.value.phase == CallPhase.ConnectingPeer)
        ) {
            nudityMonitor = NuditySafetyMonitor { confidence ->
                val peerId = currentPeerUserId
                if (peerId != null) {
                    signaling?.reportUser(
                        targetUserId = peerId,
                        reason = ReportReason.Nudity,
                        autoDetected = true,
                        confidence = confidence
                    )
                }
                signaling?.safetyAlert("nudity", confidence)
                instantDisconnect("Possible nudity detected. Ended & escalated for review.")
            }.also { it.start(remote as SurfaceView) }
        }
        if (harassmentMonitor == null) {
            harassmentMonitor = HarassmentMonitor { intensity ->
                signaling?.safetyAlert("harassment", (intensity / 100f).coerceIn(0.4f, 1f))
                _uiState.update {
                    it.copy(statusMessage = "Harassment signal detected — you can Report or Block")
                }
            }.also { it.start(0) }
        }
    }

    private fun stopSafetyMonitors() {
        stopFaceMonitor()
        stopNudityMonitor()
        harassmentMonitor?.stop()
        harassmentMonitor = null
    }

    private fun stopNudityMonitor() {
        nudityMonitor?.stop()
        nudityMonitor = null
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
        }.also { it.start(local as SurfaceView) }
    }

    private fun stopFaceMonitor() {
        faceMonitor?.stop()
        faceMonitor = null
    }

    private fun ensurePeerConnection() {
        webRtc?.createPeerConnection()
    }

    override fun onCleared() {
        stopSafetyMonitors()
        faceMonitor?.release()
        faceMonitor = null
        signaling?.disconnect()
        webRtc?.release()
        signaling = null
        webRtc = null
        super.onCleared()
    }
}
