package com.blink.randomcall.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.blink.randomcall.BuildConfig
import com.blink.randomcall.location.DeviceLocation
import com.blink.randomcall.location.DeviceLocationProvider
import com.blink.randomcall.model.UserGender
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
import java.util.Locale

enum class CallPhase {
    Idle,
    Connecting,
    Searching,
    ConnectingPeer,
    InCall,
    PeerLeft,
    Error
}

data class CallUiState(
    val phase: CallPhase = CallPhase.Idle,
    val statusMessage: String = "Meet someone new in a blink.",
    val micOn: Boolean = true,
    val camOn: Boolean = true,
    val remoteConnected: Boolean = false,
    val myGender: UserGender? = null,
    val peerGender: UserGender? = null,
    val peerLocationLabel: String? = null,
    val error: String? = null
)

class CallViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private val locationProvider = DeviceLocationProvider(application)
    private var signaling: SignalingClient? = null
    private var webRtc: WebRtcClient? = null
    private var isOfferer = false
    private var mediaStarted = false
    private var renderersReady = false
    private var selectedGender: UserGender? = null
    private var selectedLocation: DeviceLocation? = null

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
            _uiState.update {
                it.copy(
                    phase = CallPhase.ConnectingPeer,
                    statusMessage = "Match found — connecting…",
                    remoteConnected = false,
                    peerGender = peer?.gender,
                    peerLocationLabel = peer.formatLocation()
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
            webRtc?.closePeerConnection()
            _uiState.update {
                it.copy(
                    phase = CallPhase.PeerLeft,
                    statusMessage = "They left. Finding someone new…",
                    remoteConnected = false,
                    peerGender = null,
                    peerLocationLabel = null
                )
            }
            signaling?.findMatch()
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
            _uiState.update {
                it.copy(
                    phase = CallPhase.InCall,
                    statusMessage = "You're live",
                    remoteConnected = true
                )
            }
        }

        override fun onConnectionStateChanged(state: PeerConnection.PeerConnectionState) {
            when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> {
                    _uiState.update {
                        it.copy(
                            phase = CallPhase.InCall,
                            statusMessage = "You're live",
                            remoteConnected = true
                        )
                    }
                }
                PeerConnection.PeerConnectionState.FAILED,
                PeerConnection.PeerConnectionState.DISCONNECTED -> {
                    if (_uiState.value.phase == CallPhase.InCall) {
                        _uiState.update {
                            it.copy(statusMessage = "Connection unstable…")
                        }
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
        webRtc?.attachRenderers(local, remote)
        renderersReady = true
        if (!mediaStarted) {
            webRtc?.startLocalMedia(getApplication())
            mediaStarted = true
        }
    }

    fun startMatching(
        gender: UserGender,
        serverUrl: String = BuildConfig.SIGNALING_URL
    ) {
        viewModelScope.launch {
            selectedGender = gender
            _uiState.update {
                it.copy(
                    phase = CallPhase.Connecting,
                    statusMessage = "Getting your location…",
                    myGender = gender,
                    peerGender = null,
                    peerLocationLabel = null,
                    error = null
                )
            }

            selectedLocation = locationProvider.currentLocation()
            if (selectedLocation == null) {
                _uiState.update {
                    it.copy(
                        phase = CallPhase.Error,
                        statusMessage = "Couldn't get your location. Enable GPS and try again.",
                        error = "Location unavailable"
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(statusMessage = "Connecting to Blink…")
            }
            if (webRtc == null) {
                webRtc = WebRtcClient(getApplication(), webRtcListener)
            }
            signaling?.disconnect()
            signaling = SignalingClient(serverUrl, signalingListener).also { client ->
                client.setProfile(gender, selectedLocation)
                client.connect()
            }
        }
    }

    fun nextPartner() {
        webRtc?.closePeerConnection()
        _uiState.update {
            it.copy(
                phase = CallPhase.Searching,
                statusMessage = "Skipping… finding someone new",
                remoteConnected = false,
                peerGender = null,
                peerLocationLabel = null
            )
        }
        signaling?.next()
    }

    fun endCall() {
        signaling?.leave()
        signaling?.disconnect()
        signaling = null
        webRtc?.closePeerConnection()
        _uiState.update {
            CallUiState(
                phase = CallPhase.Idle,
                statusMessage = "Meet someone new in a blink.",
                micOn = it.micOn,
                camOn = it.camOn,
                myGender = selectedGender
            )
        }
    }

    fun toggleMic() {
        val on = webRtc?.toggleMic() ?: return
        _uiState.update { it.copy(micOn = on) }
    }

    fun toggleCamera() {
        val on = webRtc?.toggleCamera() ?: return
        _uiState.update { it.copy(camOn = on) }
    }

    fun switchCamera() {
        webRtc?.switchCamera()
    }

    private fun ensurePeerConnection() {
        webRtc?.createPeerConnection()
    }

    private fun PeerProfile?.formatLocation(): String? {
        val lat = this?.latitude ?: return null
        val lng = this?.longitude ?: return null
        return String.format(Locale.US, "%.4f, %.4f", lat, lng)
    }

    override fun onCleared() {
        signaling?.disconnect()
        webRtc?.release()
        signaling = null
        webRtc = null
        super.onCleared()
    }
}
