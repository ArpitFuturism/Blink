package com.blink.randomcall.viewmodel

import android.app.Application
import android.view.SurfaceView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.blink.randomcall.BuildConfig
import com.blink.randomcall.billing.SubscriptionBalances
import com.blink.randomcall.billing.SubscriptionPack
import com.blink.randomcall.billing.SubscriptionStore
import com.blink.randomcall.engagement.BlinkNotifier
import com.blink.randomcall.engagement.CoinPrices
import com.blink.randomcall.engagement.EngagementSnapshot
import com.blink.randomcall.engagement.EngagementStore
import com.blink.randomcall.engagement.GiftType
import com.blink.randomcall.engagement.QuestId
import com.blink.randomcall.engagement.SoftLanguage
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
import com.blink.randomcall.signaling.PresenceInfo
import com.blink.randomcall.signaling.SignalingClient
import com.blink.randomcall.webrtc.WebRtcClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    Preview,
    ConnectingPeer,
    InCall,
    PeerLeft,
    PostCall,
    Error
}

enum class PaywallReason {
    Preference,
    HideVideo,
    Coins,
    Boost,
    SeasonPass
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
    val peerRating: Int = 0,
    val faceVisible: Boolean = true,
    val faceRequired: Boolean = true,
    val canHideVideo: Boolean = false,
    val balances: SubscriptionBalances = SubscriptionBalances(),
    val engagement: EngagementSnapshot = EngagementSnapshot(),
    val presence: PresenceInfo = PresenceInfo(0, 0, 0),
    val language: SoftLanguage = SoftLanguage.Any,
    val showPreviewBlur: Boolean = false,
    val incomingGift: String? = null,
    val pendingFriendFrom: String? = null,
    val postCallPeerId: String? = null,
    val paywall: PaywallReason? = null,
    val showReportDialog: Boolean = false,
    val captureWarning: String? = null,
    val banned: Boolean = false,
    val error: String? = null
)

class CallViewModel(application: Application) : AndroidViewModel(application) {

    private val ageStore = AgeAssuranceStore(application)
    private val identityStore = UserIdentityStore(application)
    private val blockStore = BlockStore(application)
    private val subscriptions = SubscriptionStore(application)
    private val engagement = EngagementStore(application)
    private val notifier = BlinkNotifier(application)
    private val locationProvider = DeviceLocationProvider(application)

    private val _uiState = MutableStateFlow(
        CallUiState(
            ageVerified = ageStore.isAdultVerified(),
            engagement = engagement.current(),
            language = SoftLanguage.entries.firstOrNull {
                it.wireValue == engagement.current().lastLanguage
            } ?: SoftLanguage.Any
        )
    )
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private var signaling: SignalingClient? = null
    private var webRtc: WebRtcClient? = null
    private var isOfferer = false
    private var mediaStarted = false
    private var selectedGender: UserGender? = null
    private var selectedInterest: InterestPreference = InterestPreference.Anyone
    private var selectedLanguage: SoftLanguage = SoftLanguage.Any
    private var selectedLocation: DeviceLocation? = null
    private var preferenceCreditConsumed = false
    private var hideCreditConsumed = false
    private var faceMonitor: FacePresenceMonitor? = null
    private var nudityMonitor: NuditySafetyMonitor? = null
    private var harassmentMonitor: HarassmentMonitor? = null
    private var localSurface: SurfaceViewRenderer? = null
    private var remoteSurface: SurfaceViewRenderer? = null
    private var currentPeerUserId: String? = null
    private var callStartedAtMs = 0L
    private var talkTicker: Job? = null
    private var presencePoll: Job? = null

    init {
        engagement.noteAppOpen()
        viewModelScope.launch {
            subscriptions.balances.collect { balances ->
                _uiState.update {
                    it.copy(
                        balances = balances,
                        canHideVideo = balances.hideVideoCredits > 0 ||
                            hideCreditConsumed ||
                            engagement.current().coins >= CoinPrices.HIDE_VIDEO_MATCH
                    )
                }
            }
        }
        viewModelScope.launch {
            engagement.snapshot.collect { snap ->
                _uiState.update { it.copy(engagement = snap) }
            }
        }
        startPresencePolling()
    }

    fun submitAgeAssurance(year: Int, month: Int, day: Int, attested: Boolean) {
        ageStore.submit(year, month, day, attested)
            .onSuccess { _uiState.update { it.copy(ageVerified = true, ageError = null) } }
            .onFailure { err ->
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
            if (_uiState.value.phase != CallPhase.Idle &&
                _uiState.value.phase != CallPhase.PostCall &&
                !_uiState.value.banned
            ) {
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
            peer: PeerProfile?,
            previewMs: Long
        ) {
            val peerUserId = peer?.userId
            if (peerUserId != null && blockStore.isBlocked(peerUserId)) {
                signaling?.next()
                return
            }
            this@CallViewModel.isOfferer = isOfferer
            currentPeerUserId = peerUserId
            consumeMatchCosts()
            engagement.recordMatchStarted(peer?.country)
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        phase = CallPhase.Preview,
                        showPreviewBlur = true,
                        statusMessage = "Someone new is connecting…",
                        remoteConnected = false,
                        peerUserId = peerUserId,
                        peerGender = peer?.gender,
                        peerCountry = peer?.country,
                        peerRating = peer?.rating ?: 0
                    )
                }
                delay(previewMs.coerceIn(800L, 2500L))
                _uiState.update {
                    it.copy(
                        phase = CallPhase.ConnectingPeer,
                        showPreviewBlur = false,
                        statusMessage = "Match found — connecting…"
                    )
                }
                ensurePeerConnection()
                startSafetyMonitors()
                if (isOfferer) webRtc?.createOffer()
            }
        }

        override fun onOffer(sdp: String) {
            ensurePeerConnection()
            webRtc?.handleRemoteOffer(sdp)
        }

        override fun onAnswer(sdp: String) = webRtc?.handleRemoteAnswer(sdp) ?: Unit
        override fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
            webRtc?.addIceCandidate(candidate, sdpMid, sdpMLineIndex)
        }

        override fun onPeerLeft() = openPostCall("They left")

        override fun onBanned(reason: String) {
            stopSafetyMonitors()
            signaling?.disconnect()
            signaling = null
            _uiState.update {
                it.copy(
                    banned = true,
                    phase = CallPhase.Error,
                    statusMessage = "Account banned",
                    error = reason
                )
            }
        }

        override fun onSafetyAction(message: String) = instantDisconnect(message)

        override fun onPresence(presence: PresenceInfo) {
            _uiState.update { it.copy(presence = presence) }
        }

        override fun onPeopleWaiting(presence: PresenceInfo) {
            _uiState.update { it.copy(presence = presence) }
            if (_uiState.value.phase == CallPhase.Idle) {
                notifier.peopleWaiting(presence.online.coerceAtLeast(presence.waiting))
            }
        }

        override fun onAlmostMatched(interest: String, count: Int) {
            val hint = "$count people wanted “$interest” in the last hour"
            engagement.setAlmostMatchedHint(hint)
            if (_uiState.value.phase == CallPhase.Idle || _uiState.value.phase == CallPhase.Searching) {
                notifier.almostMatched(hint)
            }
            _uiState.update { it.copy(statusMessage = hint) }
        }

        override fun onLikeReceived(fromUserId: String) {
            engagement.recordLikeReceived()
            _uiState.update { it.copy(statusMessage = "Someone liked chatting with you ✨") }
        }

        override fun onFriendRequest(fromUserId: String) {
            engagement.addPendingFriend(fromUserId)
            _uiState.update { it.copy(pendingFriendFrom = fromUserId) }
        }

        override fun onFriendAccepted(userId: String) {
            engagement.addFriend(userId)
            _uiState.update { it.copy(statusMessage = "Friend added") }
        }

        override fun onFriendOnline(userId: String) {
            notifier.friendOnline(userId.take(8))
        }

        override fun onGiftReceived(fromUserId: String, gift: String) {
            val emoji = GiftType.entries.firstOrNull { it.name == gift }?.emoji ?: "🎁"
            _uiState.update { it.copy(incomingGift = "$emoji $gift") }
            viewModelScope.launch {
                delay(2500)
                _uiState.update { it.copy(incomingGift = null) }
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
        language: SoftLanguage = selectedLanguage,
        serverUrl: String = BuildConfig.SIGNALING_URL
    ) {
        viewModelScope.launch {
            if (!ageStore.isAdultVerified()) {
                _uiState.update { it.copy(ageVerified = false, ageError = "Age assurance required (18+).") }
                return@launch
            }
            if (interest.requiresPreferencePack) {
                val hasPack = subscriptions.canUsePreferenceFilter()
                val hasCoins = engagement.current().coins >= CoinPrices.PREFERENCE_MATCH
                if (!hasPack && !hasCoins) {
                    _uiState.update { it.copy(paywall = PaywallReason.Preference) }
                    return@launch
                }
            }

            selectedGender = gender
            selectedInterest = interest
            selectedLanguage = language
            preferenceCreditConsumed = false
            hideCreditConsumed = false
            engagement.rememberPreferences(gender.wireValue, interest.wireValue, language.wireValue)

            _uiState.update {
                it.copy(
                    phase = CallPhase.Connecting,
                    statusMessage = "Getting your location…",
                    myGender = gender,
                    language = language,
                    peerUserId = null,
                    peerGender = null,
                    peerCountry = null,
                    faceRequired = !(subscriptions.canHideVideo() ||
                        engagement.current().coins >= CoinPrices.HIDE_VIDEO_MATCH),
                    faceVisible = true,
                    camOn = true,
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
            if (webRtc == null) webRtc = WebRtcClient(getApplication(), webRtcListener)
            signaling?.disconnect()
            signaling = SignalingClient(serverUrl, signalingListener).also { client ->
                client.setIdentity(
                    userId = identityStore.userId,
                    ageVerified = true,
                    blockedIds = blockStore.blockedIds(),
                    friendIds = engagement.current().friends
                )
                client.setProfile(
                    gender = gender,
                    interest = interest,
                    language = language,
                    location = selectedLocation,
                    boost = engagement.isBoostActive()
                )
                client.connect()
            }
        }
    }

    fun setLanguage(language: SoftLanguage) {
        selectedLanguage = language
        _uiState.update { it.copy(language = language) }
    }

    fun activateBoost() {
        if (!engagement.activateBoost()) {
            _uiState.update { it.copy(paywall = PaywallReason.Boost) }
            return
        }
        _uiState.update { it.copy(statusMessage = "Boost on — priority queue for 10 min") }
    }

    fun buyCoins(small: Boolean) {
        engagement.buyCoinPack(small)
        _uiState.update { it.copy(paywall = null, statusMessage = "Coins added") }
    }

    fun buySeasonPass() {
        if (engagement.current().coins < CoinPrices.SEASON_PASS) {
            _uiState.update { it.copy(paywall = PaywallReason.SeasonPass) }
            return
        }
        engagement.activateSeasonPass()
        _uiState.update { it.copy(statusMessage = "Season pass activated") }
    }

    fun claimQuest(id: QuestId) {
        engagement.claimQuest(id)
    }

    fun purchase(pack: SubscriptionPack) {
        subscriptions.purchase(pack)
        _uiState.update { it.copy(paywall = null) }
    }

    fun dismissPaywall() = _uiState.update { it.copy(paywall = null) }
    fun openReportDialog() = _uiState.update { it.copy(showReportDialog = true) }
    fun dismissReportDialog() = _uiState.update { it.copy(showReportDialog = false) }

    fun reportPeer(reason: ReportReason) {
        currentPeerUserId?.let { signaling?.reportUser(it, reason) }
        _uiState.update { it.copy(showReportDialog = false) }
        instantDisconnect("Reported. Thanks — our moderation team will review.")
    }

    fun blockPeer() {
        currentPeerUserId?.let {
            blockStore.block(it)
            signaling?.blockUser(it)
        }
        instantDisconnect("User blocked. You won’t be matched again.")
    }

    fun sendGift(gift: GiftType) {
        if (!engagement.spendCoins(gift.coinCost)) {
            _uiState.update { it.copy(paywall = PaywallReason.Coins) }
            return
        }
        signaling?.sendGift(gift)
        _uiState.update { it.copy(statusMessage = "Sent ${gift.emoji}") }
    }

    fun ratePeer(liked: Boolean) {
        val peerId = _uiState.value.postCallPeerId ?: currentPeerUserId ?: return
        signaling?.ratePeer(peerId, liked)
        if (liked) engagement.recordLikeGiven()
    }

    fun sendFriendRequest() {
        val peerId = _uiState.value.postCallPeerId ?: currentPeerUserId ?: return
        signaling?.sendFriendRequest(peerId)
        _uiState.update { it.copy(statusMessage = "Friend request sent") }
    }

    fun acceptFriendRequest() {
        val from = _uiState.value.pendingFriendFrom ?: return
        signaling?.acceptFriend(from)
        engagement.acceptFriend(from)
        _uiState.update { it.copy(pendingFriendFrom = null, statusMessage = "Friend added") }
    }

    fun dismissFriendRequest() = _uiState.update { it.copy(pendingFriendFrom = null) }

    fun finishPostCall() {
        _uiState.update {
            CallUiState(
                ageVerified = true,
                phase = CallPhase.Idle,
                statusMessage = "Meet someone new in a blink.",
                micOn = it.micOn,
                camOn = true,
                myGender = selectedGender,
                language = selectedLanguage,
                balances = subscriptions.balances.value,
                engagement = engagement.current(),
                presence = it.presence,
                canHideVideo = subscriptions.canHideVideo()
            )
        }
    }

    fun nextPartner() {
        stopTalkTicker()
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
                showPreviewBlur = false,
                peerUserId = null,
                peerGender = null,
                peerCountry = null,
                camOn = true
            )
        }
        maybeStartFaceMonitor()
        val gender = selectedGender
        if (gender != null) {
            signaling?.setProfile(
                gender = gender,
                interest = selectedInterest,
                language = selectedLanguage,
                location = selectedLocation,
                boost = engagement.isBoostActive()
            )
        }
        signaling?.next()
    }

    fun endCall() {
        if (_uiState.value.phase == CallPhase.InCall ||
            _uiState.value.phase == CallPhase.ConnectingPeer ||
            _uiState.value.phase == CallPhase.Preview
        ) {
            openPostCall("Call ended")
        } else {
            instantDisconnect(null)
        }
    }

    fun instantDisconnect(statusMessage: String? = null) {
        stopTalkTicker()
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
                language = selectedLanguage,
                balances = subscriptions.balances.value,
                engagement = engagement.current(),
                presence = it.presence,
                canHideVideo = subscriptions.canHideVideo()
            )
        }
    }

    fun onScreenCaptureAttempt() {
        signaling?.safetyAlert("screen_capture", 1f)
        instantDisconnect("Call ended — screen capture is not allowed without consent.")
    }

    fun toggleMic() {
        val on = webRtc?.toggleMic() ?: return
        _uiState.update { it.copy(micOn = on) }
    }

    fun toggleCamera() {
        val currentlyOn = _uiState.value.camOn
        if (currentlyOn) {
            if (!hideCreditConsumed) {
                val packOk = subscriptions.canHideVideo() && subscriptions.consumeHideVideoCredit()
                val coinsOk = !packOk && engagement.spendCoins(CoinPrices.HIDE_VIDEO_MATCH)
                if (!packOk && !coinsOk) {
                    _uiState.update { it.copy(paywall = PaywallReason.HideVideo) }
                    return
                }
                hideCreditConsumed = true
            }
            webRtc?.setCameraEnabled(false)
            stopFaceMonitor()
            stopNudityMonitor()
            _uiState.update { it.copy(camOn = false, faceRequired = false, canHideVideo = true) }
        } else {
            webRtc?.setCameraEnabled(true)
            _uiState.update { it.copy(camOn = true, faceRequired = !hideCreditConsumed) }
            maybeStartFaceMonitor()
            startSafetyMonitors()
        }
    }

    fun switchCamera() = webRtc?.switchCamera() ?: Unit

    private fun consumeMatchCosts() {
        if (selectedInterest.requiresPreferencePack && !preferenceCreditConsumed) {
            if (subscriptions.canUsePreferenceFilter() && subscriptions.consumePreferenceCredit()) {
                preferenceCreditConsumed = true
            } else if (engagement.spendCoins(CoinPrices.PREFERENCE_MATCH)) {
                preferenceCreditConsumed = true
            }
        }
    }

    private fun openPostCall(message: String) {
        stopTalkTicker()
        stopSafetyMonitors()
        val peerId = currentPeerUserId
        if (callStartedAtMs > 0L) {
            val seconds = ((System.currentTimeMillis() - callStartedAtMs) / 1000L).toInt()
            engagement.recordTalkSeconds(seconds)
        }
        webRtc?.closePeerConnection()
        preferenceCreditConsumed = false
        hideCreditConsumed = false
        _uiState.update {
            it.copy(
                phase = CallPhase.PostCall,
                statusMessage = message,
                remoteConnected = false,
                showPreviewBlur = false,
                postCallPeerId = peerId,
                peerUserId = peerId
            )
        }
        currentPeerUserId = null
        callStartedAtMs = 0L
    }

    private fun markInCall() {
        if (callStartedAtMs == 0L) {
            callStartedAtMs = System.currentTimeMillis()
            startTalkTicker()
        }
        _uiState.update {
            it.copy(
                phase = CallPhase.InCall,
                statusMessage = "You're live",
                remoteConnected = true,
                showPreviewBlur = false
            )
        }
        startSafetyMonitors()
    }

    private fun startTalkTicker() {
        talkTicker?.cancel()
        talkTicker = viewModelScope.launch {
            while (true) {
                delay(15_000)
                engagement.recordTalkSeconds(15)
            }
        }
    }

    private fun stopTalkTicker() {
        talkTicker?.cancel()
        talkTicker = null
    }

    private fun startPresencePolling() {
        presencePoll?.cancel()
        presencePoll = viewModelScope.launch {
            while (true) {
                delay(20_000)
                // presence mostly comes from socket; keep engagement day rollover fresh
                engagement.noteAppOpen()
            }
        }
    }

    private fun startSafetyMonitors() {
        maybeStartFaceMonitor()
        val remote = remoteSurface
        if (remote != null && nudityMonitor == null &&
            (_uiState.value.phase == CallPhase.InCall ||
                _uiState.value.phase == CallPhase.ConnectingPeer)
        ) {
            nudityMonitor = NuditySafetyMonitor { confidence ->
                currentPeerUserId?.let {
                    signaling?.reportUser(it, ReportReason.Nudity, true, confidence)
                }
                signaling?.safetyAlert("nudity", confidence)
                instantDisconnect("Possible nudity detected. Ended & escalated for review.")
            }.also { it.start(remote as SurfaceView) }
        }
        if (harassmentMonitor == null) {
            harassmentMonitor = HarassmentMonitor { intensity ->
                signaling?.safetyAlert("harassment", (intensity / 100f).coerceIn(0.4f, 1f))
                _uiState.update {
                    it.copy(statusMessage = "Harassment signal detected — Report or Block")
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
                state.copy(
                    faceVisible = visible,
                    statusMessage = if (!visible && state.faceRequired) {
                        "Show your face on camera"
                    } else if (visible && state.statusMessage == "Show your face on camera") {
                        if (state.phase == CallPhase.InCall) "You're live" else state.statusMessage
                    } else state.statusMessage
                )
            }
        }.also { it.start(local as SurfaceView) }
    }

    private fun stopFaceMonitor() {
        faceMonitor?.stop()
        faceMonitor = null
    }

    private fun ensurePeerConnection() = webRtc?.createPeerConnection() ?: Unit

    override fun onCleared() {
        presencePoll?.cancel()
        stopTalkTicker()
        stopSafetyMonitors()
        faceMonitor?.release()
        signaling?.disconnect()
        webRtc?.release()
        super.onCleared()
    }
}
