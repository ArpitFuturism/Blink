package com.blink.randomcall.signaling

import android.util.Log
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
    val country: String?
)

class SignalingClient(
    private val serverUrl: String,
    private val listener: Listener
) {
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onWaiting()
        fun onMatched(roomId: String, isOfferer: Boolean, peerId: String, peer: PeerProfile?)
        fun onOffer(sdp: String)
        fun onAnswer(sdp: String)
        fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onPeerLeft()
        fun onBanned(reason: String)
        fun onSafetyAction(message: String)
        fun onError(message: String)
    }

    private var socket: Socket? = null
    private var userId: String? = null
    private var ageVerified: Boolean = false
    private var blockedIds: Set<String> = emptySet()
    private var gender: UserGender? = null
    private var interest: InterestPreference = InterestPreference.Anyone
    private var location: DeviceLocation? = null

    fun setIdentity(userId: String, ageVerified: Boolean, blockedIds: Set<String>) {
        this.userId = userId
        this.ageVerified = ageVerified
        this.blockedIds = blockedIds
    }

    fun setProfile(
        gender: UserGender,
        interest: InterestPreference,
        location: DeviceLocation?
    ) {
        this.gender = gender
        this.interest = interest
        this.location = location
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
                    Log.d(TAG, "Connected to signaling")
                    emit(
                        "register",
                        JSONObject()
                            .put("userId", userId)
                            .put("ageVerified", ageVerified)
                            .put("blocked", JSONArray(blockedIds.toList()))
                    )
                    listener.onConnected()
                }
                on(Socket.EVENT_DISCONNECT) {
                    listener.onDisconnected()
                }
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
                        peer = data.optJSONObject("peer")?.toPeerProfile()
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
                    listener.onSafetyAction(
                        data?.optString("message") ?: "Safety action applied"
                    )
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

    fun findMatch() {
        socket?.emit("find-match", profilePayload())
    }

    fun next() {
        socket?.emit("next", profilePayload())
    }

    fun leave() {
        socket?.emit("leave")
    }

    fun instantDisconnect() {
        socket?.emit("instant-disconnect")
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
            JSONObject()
                .put("type", type)
                .put("confidence", confidence.toDouble())
        )
    }

    fun sendOffer(sdp: String) {
        socket?.emit("offer", JSONObject().put("sdp", sdp))
    }

    fun sendAnswer(sdp: String) {
        socket?.emit("answer", JSONObject().put("sdp", sdp))
    }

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
            .put("country", location?.country)
    }

    private fun JSONObject.toPeerProfile(): PeerProfile {
        return PeerProfile(
            userId = optString("userId").ifBlank { null },
            gender = UserGender.fromWire(optString("gender").ifBlank { null }),
            country = optString("country").ifBlank { null }
        )
    }

    companion object {
        private const val TAG = "SignalingClient"
    }
}
