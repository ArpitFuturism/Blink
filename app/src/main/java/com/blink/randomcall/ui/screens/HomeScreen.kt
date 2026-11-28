package com.blink.randomcall.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blink.randomcall.billing.SubscriptionBalances
import com.blink.randomcall.billing.SubscriptionPack
import com.blink.randomcall.model.InterestPreference
import com.blink.randomcall.model.UserGender
import com.blink.randomcall.ui.components.PurchaseDialog
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal
import com.blink.randomcall.ui.theme.SignalDim

@Composable
fun HomeScreen(
    balances: SubscriptionBalances,
    onPurchase: (SubscriptionPack) -> Unit,
    onStart: (gender: UserGender, interest: InterestPreference) -> Unit
) {
    var selectedGender by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedInterest by rememberSaveable { mutableStateOf(InterestPreference.Anyone.wireValue) }
    var pendingPack by rememberSaveable { mutableStateOf<String?>(null) }

    val gender = selectedGender?.let { UserGender.fromWire(it) }
    val interest = InterestPreference.fromWire(selectedInterest)
    val packToBuy = pendingPack?.let { name ->
        SubscriptionPack.entries.firstOrNull { it.name == name }
    }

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
                    center = Offset(w * (0.2f + drift * 0.15f), h * 0.22f),
                    radius = w * 0.55f
                ),
                center = Offset(w * (0.2f + drift * 0.15f), h * 0.22f),
                radius = w * 0.55f
            )
            drawCircle(
                color = Signal.copy(alpha = 0.28f),
                radius = 40f * ring,
                center = Offset(w * 0.5f, h * 0.18f),
                style = Stroke(width = 3f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "BLINK", style = BlinkTypography.displayLarge, color = Fog)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Random video. Real people.",
                style = BlinkTypography.bodyLarge,
                color = Mist,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))
            SectionLabel("I am")
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UserGender.entries.forEach { option ->
                    ChoiceChip(
                        label = option.label,
                        selected = gender == option,
                        onClick = { selectedGender = option.wireValue },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            SectionLabel("Interested in")
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Anyone is free · Specific choice ₹${SubscriptionPack.Preference.priceInr} / ${SubscriptionPack.Preference.matches} matches",
                style = BlinkTypography.bodyMedium,
                color = SignalDim,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InterestPreference.entries.take(2).forEach { option ->
                    ChoiceChip(
                        label = option.label,
                        selected = interest == option,
                        onClick = { selectedInterest = option.wireValue },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InterestPreference.entries.drop(2).forEach { option ->
                    ChoiceChip(
                        label = option.label,
                        selected = interest == option,
                        onClick = { selectedInterest = option.wireValue },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            CreditsCard(
                balances = balances,
                onBuyPreference = { pendingPack = SubscriptionPack.Preference.name },
                onBuyHideVideo = { pendingPack = SubscriptionPack.HideVideo.name }
            )

            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = {
                    val g = gender ?: return@Button
                    if (interest.requiresPreferencePack && balances.preferenceCredits <= 0) {
                        pendingPack = SubscriptionPack.Preference.name
                        return@Button
                    }
                    onStart(g, interest)
                },
                enabled = gender != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Signal,
                    contentColor = Ink,
                    disabledContainerColor = Signal.copy(alpha = 0.28f),
                    disabledContentColor = Ink.copy(alpha = 0.5f)
                )
            ) {
                Text("Start random call", style = BlinkTypography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Camera stays on · Face required unless Hide video pack · Min 5s per call",
                style = BlinkTypography.bodyMedium,
                color = SignalDim,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (packToBuy != null) {
        PurchaseDialog(
            pack = packToBuy,
            onConfirm = {
                onPurchase(packToBuy)
                pendingPack = null
            },
            onDismiss = { pendingPack = null }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text = text, style = BlinkTypography.bodyMedium, color = Mist)
}

@Composable
private fun CreditsCard(
    balances: SubscriptionBalances,
    onBuyPreference: () -> Unit,
    onBuyHideVideo: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x22121C19), RoundedCornerShape(16.dp))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Text("Your packs", style = BlinkTypography.labelLarge, color = Fog)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Choice matches left: ${balances.preferenceCredits}",
            style = BlinkTypography.bodyMedium,
            color = Mist
        )
        Text(
            text = "Hide video left: ${balances.hideVideoCredits}",
            style = BlinkTypography.bodyMedium,
            color = Mist
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBuyPreference, modifier = Modifier.weight(1f)) {
                Text("₹99 choice", color = Signal)
            }
            TextButton(onClick = onBuyHideVideo, modifier = Modifier.weight(1f)) {
                Text("₹199 hide", color = Signal)
            }
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .height(46.dp)
            .background(
                color = if (selected) Signal.copy(alpha = 0.2f) else Color(0x22121C19),
                shape = shape
            )
            .border(
                width = 1.dp,
                color = if (selected) Signal else Color(0x33FFFFFF),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = BlinkTypography.bodyMedium,
            color = if (selected) Signal else Fog,
            textAlign = TextAlign.Center
        )
    }
}
