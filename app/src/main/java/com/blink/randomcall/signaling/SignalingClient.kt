package com.blink.randomcall.signaling

import android.util.Log
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONObject
import java.net.URISyntaxException

class SignalingClient(
    private val serverUrl: String,
    private val listener: Listener
) {
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onWaiting()
        fun onMatched(roomId: String, isOfferer: Boolean, peerId: String)
        fun onOffer(sdp: String)
        fun onAnswer(sdp: String)
        fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onPeerLeft()
        fun onError(message: String)
    }

    private var socket: Socket? = null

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
                    listener.onConnected()
                }
                on(Socket.EVENT_DISCONNECT) {
                    Log.d(TAG, "Disconnected from signaling")
                    listener.onDisconnected()
                }
                on(Socket.EVENT_CONNECT_ERROR) { args ->
                    val msg = args.firstOrNull()?.toString() ?: "Connection failed"
                    Log.e(TAG, "Connect error: $msg")
                    listener.onError("Can't reach matchmaking server. Is it running?")
                }
                on("waiting") {
                    listener.onWaiting()
                }
                on("matched") { args ->
                    val data = args.firstOrNull() as? JSONObject ?: return@on
                    listener.onMatched(
                        roomId = data.getString("roomId"),
                        isOfferer = data.getBoolean("isOfferer"),
                        peerId = data.getString("peerId")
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
                on("peer-left") {
                    listener.onPeerLeft()
                }
                connect()
            }
        } catch (e: URISyntaxException) {
            listener.onError("Invalid server URL: $serverUrl")
        }
    }

    fun findMatch() {
        socket?.emit("find-match")
    }

    fun next() {
        socket?.emit("next")
    }

    fun leave() {
        socket?.emit("leave")
    }

    fun sendOffer(sdp: String) {
        socket?.emit("offer", JSONObject().put("sdp", sdp))
    }

    fun sendAnswer(sdp: String) {
        socket?.emit("answer", JSONObject().put("sdp", sdp))
    }

    fun sendIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        val payload = JSONObject()
            .put("candidate", candidate)
            .put("sdpMid", sdpMid)
            .put("sdpMLineIndex", sdpMLineIndex)
        socket?.emit("ice-candidate", payload)
    }

    fun disconnect() {
        socket?.off()
        socket?.disconnect()
        socket = null
    }

    companion object {
        private const val TAG = "SignalingClient"
    }
}
