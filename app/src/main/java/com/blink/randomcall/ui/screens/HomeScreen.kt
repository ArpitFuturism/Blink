package com.blink.randomcall.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal
import com.blink.randomcall.ui.theme.SignalDim
import com.blink.randomcall.ui.theme.BlinkTypography

@Composable
fun HomeScreen(
    onStart: () -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val ring by pulse.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring"
    )
    val drift by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "drift"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF07140F),
                        Color(0xFF0A1210),
                        Color(0xFF0E1A22)
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Signal.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(w * (0.2f + drift * 0.15f), h * 0.28f),
                    radius = w * 0.55f
                ),
                center = Offset(w * (0.2f + drift * 0.15f), h * 0.28f),
                radius = w * 0.55f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1B6B8A).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * 0.85f, h * (0.65f - drift * 0.08f)),
                    radius = w * 0.5f
                ),
                center = Offset(w * 0.85f, h * (0.65f - drift * 0.08f)),
                radius = w * 0.5f
            )
            drawCircle(
                color = Signal.copy(alpha = 0.35f),
                radius = 48f * ring,
                center = Offset(w * 0.5f, h * 0.38f),
                style = Stroke(width = 3f)
            )
            drawCircle(
                color = Signal.copy(alpha = 0.15f),
                radius = 78f * ring,
                center = Offset(w * 0.5f, h * 0.38f),
                style = Stroke(width = 2f)
            )
            drawCircle(
                color = Signal,
                radius = 10f,
                center = Offset(w * 0.5f, h * 0.38f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "BLINK",
                    style = BlinkTypography.displayLarge,
                    color = Fog
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Random video. Real people.\nOne tap to meet someone new.",
                    style = BlinkTypography.bodyLarge,
                    color = Mist,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Signal,
                        contentColor = Ink
                    )
                ) {
                    Text(
                        text = "Start random call",
                        style = BlinkTypography.labelLarge
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Camera & mic required · Be kind",
                    style = BlinkTypography.bodyMedium,
                    color = SignalDim
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
