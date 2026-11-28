package com.blink.randomcall.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.blink.randomcall.engagement.GiftType
import com.blink.randomcall.ui.components.VideoSurface
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Ember
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Glass
import com.blink.randomcall.ui.theme.GlassBorder
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal
import com.blink.randomcall.viewmodel.CallPhase
import com.blink.randomcall.viewmodel.CallUiState
import org.webrtc.SurfaceViewRenderer

@Composable
fun CallScreen(
    state: CallUiState,
    onRenderersReady: (local: SurfaceViewRenderer, remote: SurfaceViewRenderer) -> Unit,
    onToggleMic: () -> Unit,
    onToggleCam: () -> Unit,
    onSwitchCamera: () -> Unit,
    onNext: () -> Unit,
    onEnd: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onSendGift: (GiftType) -> Unit
) {
    var localReady by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var remoteReady by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    fun maybeNotify() {
        val local = localReady
        val remote = remoteReady
        if (local != null && remote != null) {
            onRenderersReady(local, remote)
        }
    }

    val searching = state.phase == CallPhase.Searching ||
        state.phase == CallPhase.Connecting ||
        state.phase == CallPhase.ConnectingPeer ||
        state.phase == CallPhase.Preview ||
        state.phase == CallPhase.PeerLeft

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
    ) {
        VideoSurface(
            modifier = Modifier
                .fillMaxSize()
                .then(if (state.showPreviewBlur) Modifier.blur(22.dp) else Modifier),
            onReady = {
                remoteReady = it
                maybeNotify()
            }
        )

        AnimatedVisibility(
            visible = (searching || !state.remoteConnected) && !state.showPreviewBlur,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            SearchingOverlay(message = state.statusMessage)
        }

        if (state.showPreviewBlur) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA0A1210)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("New match", style = BlinkTypography.headlineMedium, color = Fog)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        listOfNotNull(state.peerGender?.label, state.peerCountry).joinToString(" · ")
                            .ifBlank { "Connecting…" },
                        color = Signal
                    )
                }
            }
        }

        state.incomingGift?.let { gift ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Glass, RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Text(gift, style = BlinkTypography.headlineMedium, color = Fog)
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
                .width(120.dp)
                .height(160.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .background(Color.Black)
        ) {
            VideoSurface(
                modifier = Modifier.fillMaxSize(),
                onReady = {
                    localReady = it
                    maybeNotify()
                }
            )
        }

        if (state.phase == CallPhase.InCall || state.phase == CallPhase.ConnectingPeer) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onReport,
                    modifier = Modifier
                        .background(Glass, RoundedCornerShape(20.dp))
                        .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                ) {
                    Icon(Icons.Default.Flag, contentDescription = null, tint = Ember, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Report", color = Fog, style = BlinkTypography.bodyMedium)
                }
                TextButton(
                    onClick = onBlock,
                    modifier = Modifier
                        .background(Glass, RoundedCornerShape(20.dp))
                        .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                ) {
                    Icon(Icons.Default.Block, contentDescription = null, tint = Ember, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Block", color = Fog, style = BlinkTypography.bodyMedium)
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xEE0A1210))
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.phase == CallPhase.InCall || state.phase == CallPhase.ConnectingPeer) {
                Text(
                    text = state.statusMessage,
                    style = BlinkTypography.bodyMedium,
                    color = Mist
                )
                val peerBits = buildList {
                    state.peerGender?.label?.let { add(it) }
                    state.peerCountry?.let { add(it) }
                    if (state.peerRating > 0) add("★ ${state.peerRating}")
                }
                if (peerBits.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = peerBits.joinToString(" · "),
                        style = BlinkTypography.bodyMedium,
                        color = Signal
                    )
                }
                if (state.faceRequired && !state.faceVisible && state.camOn) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Face not detected — keep your face on camera",
                        style = BlinkTypography.bodyMedium,
                        color = Ember
                    )
                }
                if (state.phase == CallPhase.InCall) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GiftType.entries.forEach { gift ->
                            TextButton(
                                onClick = { onSendGift(gift) },
                                modifier = Modifier
                                    .background(Glass, RoundedCornerShape(16.dp))
                                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                            ) {
                                Text("${gift.emoji}", color = Fog)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (state.phase == CallPhase.Error) {
                Text(
                    text = state.error ?: "Something went wrong",
                    style = BlinkTypography.bodyMedium,
                    color = Ember
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlButton(
                    onClick = onToggleMic,
                    container = Glass,
                    content = {
                        Icon(
                            imageVector = if (state.micOn) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = "Microphone",
                            tint = Fog
                        )
                    }
                )
                ControlButton(
                    onClick = onToggleCam,
                    container = if (state.camOn && !state.canHideVideo) {
                        Glass.copy(alpha = 0.45f)
                    } else {
                        Glass
                    },
                    content = {
                        Icon(
                            imageVector = if (state.camOn) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            contentDescription = "Camera",
                            tint = if (state.camOn && !state.canHideVideo) Mist else Fog
                        )
                    }
                )
                ControlButton(
                    onClick = onSwitchCamera,
                    container = Glass,
                    content = {
                        Icon(
                            imageVector = Icons.Default.Cameraswitch,
                            contentDescription = "Flip camera",
                            tint = Fog
                        )
                    }
                )
                ControlButton(
                    onClick = onNext,
                    container = Signal.copy(alpha = 0.2f),
                    content = {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next person",
                            tint = Signal
                        )
                    }
                )
                ControlButton(
                    onClick = onEnd,
                    container = Ember,
                    content = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "End call instantly",
                            tint = Fog
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun SearchingOverlay(message: String) {
    val pulse = rememberInfiniteTransition(label = "search")
    val scale by pulse.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )
    val alpha by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF00A1210), Color(0xE60A1210))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(120.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                        }
                        .border(2.dp, Signal, CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .background(Signal, CircleShape)
                )
            }
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = "BLINK",
                style = BlinkTypography.headlineMedium,
                color = Fog
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = BlinkTypography.bodyLarge,
                color = Mist
            )
        }
    }
}

@Composable
private fun ControlButton(
    onClick: () -> Unit,
    container: Color,
    content: @Composable () -> Unit,
    enabled: Boolean = true
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(container)
            .border(1.dp, GlassBorder, CircleShape)
    ) {
        content()
    }
}
