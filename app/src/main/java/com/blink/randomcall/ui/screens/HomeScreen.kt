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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    balances: SubscriptionBalances,
    onPurchase: (SubscriptionPack) -> Unit,
    onStart: (gender: UserGender, interest: InterestPreference) -> Unit
) {
    var selectedGender by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedInterest by rememberSaveable { mutableStateOf(InterestPreference.Anyone.wireValue) }
    var pendingPack by rememberSaveable { mutableStateOf<String?>(null) }
    var interestExpanded by rememberSaveable { mutableStateOf(false) }
    var showPacksSheet by rememberSaveable { mutableStateOf(false) }

    val gender = selectedGender?.let { UserGender.fromWire(it) }
    val interest = InterestPreference.fromWire(selectedInterest)
    val packToBuy = pendingPack?.let { name ->
        SubscriptionPack.entries.firstOrNull { it.name == name }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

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

        IconButton(
            onClick = { showPacksSheet = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 40.dp, end = 16.dp)
                .size(44.dp)
                .background(Color(0x33121C19), CircleShape)
                .border(1.dp, Color(0x33FFFFFF), CircleShape)
        ) {
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = "Your packs",
                tint = Signal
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
                Text(
                    text = "I am",
                    style = BlinkTypography.bodyMedium,
                    color = Mist
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    UserGender.entries.forEach { option ->
                        GenderChip(
                            label = option.label,
                            selected = gender == option,
                            onClick = { selectedGender = option.wireValue },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Interested in",
                    style = BlinkTypography.bodyMedium,
                    color = Mist
                )
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .background(Color(0x22121C19), RoundedCornerShape(14.dp))
                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                            .clickable { interestExpanded = true }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = interest.label,
                            style = BlinkTypography.bodyLarge,
                            color = Fog
                        )
                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = Mist
                        )
                    }
                    DropdownMenu(
                        expanded = interestExpanded,
                        onDismissRequest = { interestExpanded = false },
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .background(Ink)
                    ) {
                        InterestPreference.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (option == InterestPreference.Anyone) {
                                            option.label
                                        } else {
                                            "${option.label} · ₹99 pack"
                                        },
                                        color = if (interest == option) Signal else Fog
                                    )
                                },
                                onClick = {
                                    selectedInterest = option.wireValue
                                    interestExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))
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
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Signal,
                        contentColor = Ink,
                        disabledContainerColor = Signal.copy(alpha = 0.28f),
                        disabledContentColor = Ink.copy(alpha = 0.5f)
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

    if (showPacksSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPacksSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF0F1A17),
            contentColor = Fog
        ) {
            PacksBottomSheet(
                balances = balances,
                onBuyPreference = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        showPacksSheet = false
                        pendingPack = SubscriptionPack.Preference.name
                    }
                },
                onBuyHideVideo = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        showPacksSheet = false
                        pendingPack = SubscriptionPack.HideVideo.name
                    }
                }
            )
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
private fun PacksBottomSheet(
    balances: SubscriptionBalances,
    onBuyPreference: () -> Unit,
    onBuyHideVideo: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp)
    ) {
        Text("Your packs", style = BlinkTypography.headlineMedium, color = Fog)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Buy credits for choice matching and hiding your camera.",
            style = BlinkTypography.bodyMedium,
            color = Mist
        )
        Spacer(modifier = Modifier.height(20.dp))

        PackRow(
            title = SubscriptionPack.Preference.title,
            detail = "₹${SubscriptionPack.Preference.priceInr} · ${SubscriptionPack.Preference.matches} matches",
            left = "${balances.preferenceCredits} left",
            description = SubscriptionPack.Preference.description,
            onBuy = onBuyPreference
        )
        Spacer(modifier = Modifier.height(14.dp))
        PackRow(
            title = SubscriptionPack.HideVideo.title,
            detail = "₹${SubscriptionPack.HideVideo.priceInr} · ${SubscriptionPack.HideVideo.matches} matches",
            left = "${balances.hideVideoCredits} left",
            description = SubscriptionPack.HideVideo.description,
            onBuy = onBuyHideVideo
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun PackRow(
    title: String,
    detail: String,
    left: String,
    description: String,
    onBuy: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x22121C19), RoundedCornerShape(16.dp))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = BlinkTypography.labelLarge, color = Fog)
                Spacer(modifier = Modifier.height(4.dp))
                Text(detail, style = BlinkTypography.bodyMedium, color = Signal)
            }
            Text(left, style = BlinkTypography.bodyMedium, color = Mist)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(description, style = BlinkTypography.bodyMedium, color = Mist)
        Spacer(modifier = Modifier.height(10.dp))
        TextButton(onClick = onBuy) {
            Text("Buy", color = Signal)
        }
    }
}

@Composable
private fun GenderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .height(48.dp)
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
            .padding(horizontal = 6.dp),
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
