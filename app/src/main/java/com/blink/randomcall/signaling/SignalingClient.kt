package com.blink.randomcall.signaling

import android.util.Log
import com.blink.randomcall.engagement.GiftType
import com.blink.randomcall.engagement.SoftLanguage
import com.blink.randomcall.location.DeviceLocation
import com.blink.randomcall.model.InterestPreference
import com.blink.randomcall.model.UserGender
import com.blink.randomcall.safety.ReportReason
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONArray
import org.json.JSONObject
import java.net.URISyntaxException

data class PeerProfile(
    val userId: String?,
    val gender: UserGender?,
    val country: String?,
    val language: String? = null,
    val rating: Int = 0
)

data class PresenceInfo(
    val online: Int,
    val waiting: Int,
    val inCall: Int
)

class SignalingClient(
    private val serverUrl: String,
    private val listener: Listener
) {
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onWaiting()
        fun onMatched(roomId: String, isOfferer: Boolean, peerId: String, peer: PeerProfile?, previewMs: Long)
        fun onOffer(sdp: String)
        fun onAnswer(sdp: String)
        fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onPeerLeft()
        fun onBanned(reason: String)
        fun onSafetyAction(message: String)
        fun onPresence(presence: PresenceInfo)
        fun onPeopleWaiting(presence: PresenceInfo)
        fun onAlmostMatched(interest: String, count: Int)
        fun onLikeReceived(fromUserId: String)
        fun onFriendRequest(fromUserId: String)
        fun onFriendAccepted(userId: String)
        fun onFriendOnline(userId: String)
        fun onGiftReceived(fromUserId: String, gift: String)
        fun onError(message: String)
    }

    private var socket: Socket? = null
    private var userId: String? = null
    private var ageVerified: Boolean = false
    private var blockedIds: Set<String> = emptySet()
    private var friendIds: Set<String> = emptySet()
    private var gender: UserGender? = null
    private var interest: InterestPreference = InterestPreference.Anyone
    private var language: SoftLanguage = SoftLanguage.Any
    private var location: DeviceLocation? = null
    private var boost: Boolean = false

    fun setIdentity(
        userId: String,
        ageVerified: Boolean,
        blockedIds: Set<String>,
        friendIds: Set<String>
    ) {
        this.userId = userId
        this.ageVerified = ageVerified
        this.blockedIds = blockedIds
        this.friendIds = friendIds
    }

    fun setProfile(
        gender: UserGender,
        interest: InterestPreference,
        language: SoftLanguage,
        location: DeviceLocation?,
        boost: Boolean
    ) {
        this.gender = gender
        this.interest = interest
        this.language = language
        this.location = location
        this.boost = boost
    }

    fun connect() {
        if (socket?.connected() == true) return
        try {
            val options = IO.Options.builder()
                .setForceNew(true)
                .setReconnection(true)
                .setTransports(arrayOf("websocket"))
                .build()
            socket = IO.socket(serverUrl, options).apply {
                on(Socket.EVENT_CONNECT) {
                    emit(
                        "register",
                        JSONObject()
                            .put("userId", userId)
                            .put("ageVerified", ageVerified)
                            .put("blocked", JSONArray(blockedIds.toList()))
                            .put("friends", JSONArray(friendIds.toList()))
                    )
                    listener.onConnected()
                }
                on(Socket.EVENT_DISCONNECT) { listener.onDisconnected() }
                on(Socket.EVENT_CONNECT_ERROR) {
                    listener.onError("Can't reach matchmaking server. Is it running?")
                }
                on("waiting") { listener.onWaiting() }
                on("matched") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onMatched(
                        roomId = data.getString("roomId"),
                        isOfferer = data.getBoolean("isOfferer"),
                        peerId = data.getString("peerId"),
                        peer = data.optJSONObject("peer")?.toPeerProfile(),
                        previewMs = data.optLong("previewMs", 1600L)
                    )
                }
                on("offer") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onOffer(data.getString("sdp"))
                }
                on("answer") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onAnswer(data.getString("sdp"))
                }
                on("ice-candidate") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onIceCandidate(
                        candidate = data.getString("candidate"),
                        sdpMid = if (data.isNull("sdpMid")) null else data.getString("sdpMid"),
                        sdpMLineIndex = data.optInt("sdpMLineIndex", 0)
                    )
                }
                on("peer-left") { listener.onPeerLeft() }
                on("banned") { args ->
                    val data = args.firstOrNull() as? JSONObject
                    listener.onBanned(data?.optString("reason") ?: "Account banned")
                }
                on("safety-action") { args ->
                    val data = args.firstOrNull() as? JSONObject
                    listener.onSafetyAction(data?.optString("message") ?: "Safety action applied")
                }
                on("presence") { args ->
                    (args.firstOrNull() as? JSONObject)?.toPresence()?.let(listener::onPresence)
                }
                on("people-waiting") { args ->
                    (args.firstOrNull() as? JSONObject)?.toPresence()?.let(listener::onPeopleWaiting)
                }
                on("almost-matched") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    val interestName = data.optString("interest")
                    val count = data.optInt("count", 0)
                    if (count > 0 && interestName.isNotBlank()) {
                        listener.onAlmostMatched(interestName, count)
                    }
                }
                on("like-received") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onLikeReceived(data.optString("fromUserId"))
                }
                on("friend-request") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onFriendRequest(data.optString("fromUserId"))
                }
                on("friend-accepted") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onFriendAccepted(data.optString("userId"))
                }
                on("friend-online") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onFriendOnline(data.optString("userId"))
                }
                on("gift-received") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onGiftReceived(data.optString("fromUserId"), data.optString("gift"))
                }
                on("error-message") { args ->
                    val data = args.firstOrNull() as? JSONObject
                    listener.onError(data?.optString("message") ?: "Server error")
                }
                connect()
            }
        } catch (_: URISyntaxException) {
            listener.onError("Invalid server URL: $serverUrl")
        }
    }

    fun findMatch() = socket?.emit("find-match", profilePayload())
    fun next() = socket?.emit("next", profilePayload())
    fun leave() = socket?.emit("leave")
    fun instantDisconnect() = socket?.emit("instant-disconnect")

    fun ratePeer(targetUserId: String, liked: Boolean) {
        socket?.emit(
            "rate-peer",
            JSONObject().put("targetUserId", targetUserId).put("liked", liked)
        )
    }

    fun sendFriendRequest(targetUserId: String) {
        socket?.emit("friend-request", JSONObject().put("targetUserId", targetUserId))
    }

    fun acceptFriend(fromUserId: String) {
        socket?.emit("friend-accept", JSONObject().put("fromUserId", fromUserId))
    }

    fun sendGift(gift: GiftType) {
        socket?.emit("send-gift", JSONObject().put("gift", gift.name))
    }

    fun reportUser(
        targetUserId: String,
        reason: ReportReason,
        autoDetected: Boolean = false,
        confidence: Float? = null
    ) {
        val payload = JSONObject()
            .put("targetUserId", targetUserId)
            .put("reason", reason.wireValue)
            .put("autoDetected", autoDetected)
        if (confidence != null) payload.put("confidence", confidence.toDouble())
        socket?.emit("report-user", payload)
    }

    fun blockUser(targetUserId: String) {
        socket?.emit("block-user", JSONObject().put("targetUserId", targetUserId))
    }

    fun safetyAlert(type: String, confidence: Float) {
        socket?.emit(
            "safety-alert",
            JSONObject().put("type", type).put("confidence", confidence.toDouble())
        )
    }

    fun sendOffer(sdp: String) = socket?.emit("offer", JSONObject().put("sdp", sdp))
    fun sendAnswer(sdp: String) = socket?.emit("answer", JSONObject().put("sdp", sdp))
    fun sendIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        socket?.emit(
            "ice-candidate",
            JSONObject()
                .put("candidate", candidate)
                .put("sdpMid", sdpMid)
                .put("sdpMLineIndex", sdpMLineIndex)
        )
    }

    fun disconnect() {
        socket?.off()
        socket?.disconnect()
        socket = null
    }

    private fun profilePayload(): JSONObject {
        return JSONObject()
            .put("userId", userId)
            .put("ageVerified", ageVerified)
            .put("gender", gender?.wireValue)
            .put("interestedIn", interest.wireValue)
            .put("language", language.wireValue)
            .put("country", location?.country)
            .put("boost", boost)
    }

    private fun JSONObject.toPeerProfile() = PeerProfile(
        userId = optString("userId").ifBlank { null },
        gender = UserGender.fromWire(optString("gender").ifBlank { null }),
        country = optString("country").ifBlank { null },
        language = optString("language").ifBlank { null },
        rating = optInt("rating", 0)
    )

    private fun JSONObject.toPresence() = PresenceInfo(
        online = optInt("online", 0),
        waiting = optInt("waiting", 0),
        inCall = optInt("inCall", 0)
    )

    companion object {
        private const val TAG = "SignalingClient"
    }
}
