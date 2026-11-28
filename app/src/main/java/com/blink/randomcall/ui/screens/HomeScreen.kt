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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.blink.randomcall.engagement.CoinPrices
import com.blink.randomcall.engagement.EngagementSnapshot
import com.blink.randomcall.engagement.QuestId
import com.blink.randomcall.engagement.SoftLanguage
import com.blink.randomcall.model.InterestPreference
import com.blink.randomcall.model.UserGender
import com.blink.randomcall.signaling.PresenceInfo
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
    engagement: EngagementSnapshot,
    presence: PresenceInfo,
    language: SoftLanguage,
    onLanguageChange: (SoftLanguage) -> Unit,
    onPurchase: (SubscriptionPack) -> Unit,
    onBuyCoins: (small: Boolean) -> Unit,
    onBoost: () -> Unit,
    onSeasonPass: () -> Unit,
    onClaimQuest: (QuestId) -> Unit,
    onStart: (gender: UserGender, interest: InterestPreference, language: SoftLanguage) -> Unit
) {
    var selectedGender by rememberSaveable {
        mutableStateOf(engagement.lastGender)
    }
    var selectedInterest by rememberSaveable {
        mutableStateOf(engagement.lastInterest ?: InterestPreference.Anyone.wireValue)
    }
    var pendingPack by rememberSaveable { mutableStateOf<String?>(null) }
    var interestExpanded by rememberSaveable { mutableStateOf(false) }
    var languageExpanded by rememberSaveable { mutableStateOf(false) }
    var showPacksSheet by rememberSaveable { mutableStateOf(false) }
    var showMapSheet by rememberSaveable { mutableStateOf(false) }
    var showQuestSheet by rememberSaveable { mutableStateOf(false) }

    val gender = selectedGender?.let { UserGender.fromWire(it) }
    val interest = InterestPreference.fromWire(selectedInterest)
    val packToBuy = pendingPack?.let { name -> SubscriptionPack.entries.firstOrNull { it.name == name } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val pulse = rememberInfiniteTransition(label = "pulse")
    val ring by pulse.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse),
        label = "ring"
    )
    val drift by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF07140F), Color(0xFF0A1210), Color(0xFF0E1A22)))
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Signal.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(w * (0.2f + drift * 0.15f), h * 0.28f),
                    radius = w * 0.55f
                ),
                center = Offset(w * (0.2f + drift * 0.15f), h * 0.28f),
                radius = w * 0.55f
            )
            drawCircle(
                color = Signal.copy(alpha = 0.35f),
                radius = 48f * ring,
                center = Offset(w * 0.5f, h * 0.34f),
                style = Stroke(width = 3f)
            )
            drawCircle(color = Signal, radius = 10f, center = Offset(w * 0.5f, h * 0.34f))
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 36.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = { showMapSheet = true },
                modifier = Modifier
                    .size(42.dp)
                    .background(Color(0x33121C19), CircleShape)
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
            ) { Icon(Icons.Default.Map, null, tint = Signal) }
            IconButton(
                onClick = { showPacksSheet = true },
                modifier = Modifier
                    .size(42.dp)
                    .background(Color(0x33121C19), CircleShape)
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
            ) { Icon(Icons.Default.Visibility, null, tint = Signal) }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("BLINK", style = BlinkTypography.displayLarge, color = Fog)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "${presence.online} online · ${presence.waiting} waiting",
                style = BlinkTypography.bodyMedium,
                color = Signal
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Lv ${engagement.level} · ${engagement.coins} coins · 🔥 ${engagement.streakDays} day streak",
                style = BlinkTypography.bodyMedium,
                color = Mist
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { engagement.xpProgress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = Signal,
                trackColor = Color(0x33FFFFFF)
            )
            engagement.almostMatchedHint?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it, style = BlinkTypography.bodyMedium, color = SignalDim, textAlign = TextAlign.Center)
            }

            Spacer(modifier = Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onBoost) {
                    Icon(Icons.Default.Bolt, null, tint = Signal, modifier = Modifier.size(16.dp))
                    Text(
                        if (engagement.boostActiveUntilMs > System.currentTimeMillis()) " Boost on"
                        else " Boost",
                        color = Signal
                    )
                }
                TextButton(onClick = { showQuestSheet = true }) {
                    Text("Quests", color = Signal)
                }
                TextButton(onClick = onSeasonPass) {
                    Text(if (engagement.seasonPassActive) "Pass ✓" else "Season", color = Signal)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text("I am", style = BlinkTypography.bodyMedium, color = Mist)
            Spacer(modifier = Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UserGender.entries.forEach { option ->
                    ChoiceChip(
                        label = option.label,
                        selected = gender == option,
                        onClick = { selectedGender = option.wireValue },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("Interested in", style = BlinkTypography.bodyMedium, color = Mist)
            Spacer(modifier = Modifier.height(8.dp))
            DropdownField(
                label = interest.label,
                expanded = interestExpanded,
                onExpand = { interestExpanded = true },
                onDismiss = { interestExpanded = false }
            ) {
                InterestPreference.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (option.requiresPreferencePack) "${option.label} · coins/pack"
                                else option.label,
                                color = Fog
                            )
                        },
                        onClick = {
                            selectedInterest = option.wireValue
                            interestExpanded = false
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Language", style = BlinkTypography.bodyMedium, color = Mist)
            Spacer(modifier = Modifier.height(8.dp))
            DropdownField(
                label = language.label,
                expanded = languageExpanded,
                onExpand = { languageExpanded = true },
                onDismiss = { languageExpanded = false }
            ) {
                SoftLanguage.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label, color = Fog) },
                        onClick = {
                            onLanguageChange(option)
                            languageExpanded = false
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = {
                    val g = gender ?: return@Button
                    onStart(g, interest, language)
                },
                enabled = gender != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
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
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                "Camera on · Face required · Be kind",
                style = BlinkTypography.bodyMedium,
                color = SignalDim
            )
            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showPacksSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPacksSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF0F1A17)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(24.dp)
            ) {
                Text("Wallet & packs", style = BlinkTypography.headlineMedium, color = Fog)
                Spacer(Modifier.height(8.dp))
                Text("${engagement.coins} coins", color = Signal, style = BlinkTypography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Text("Choice left: ${balances.preferenceCredits} · Hide left: ${balances.hideVideoCredits}", color = Mist)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { onBuyCoins(true) }) {
                    Text("Buy ${CoinPrices.COIN_PACK_SMALL_AMOUNT} coins · ₹${CoinPrices.COIN_PACK_SMALL}", color = Signal)
                }
                TextButton(onClick = { onBuyCoins(false) }) {
                    Text("Buy ${CoinPrices.COIN_PACK_LARGE_AMOUNT} coins · ₹${CoinPrices.COIN_PACK_LARGE}", color = Signal)
                }
                TextButton(onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        showPacksSheet = false
                        pendingPack = SubscriptionPack.Preference.name
                    }
                }) { Text("₹99 choice pack", color = Signal) }
                TextButton(onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        showPacksSheet = false
                        pendingPack = SubscriptionPack.HideVideo.name
                    }
                }) { Text("₹199 hide pack", color = Signal) }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showMapSheet) {
        ModalBottomSheet(onDismissRequest = { showMapSheet = false }, containerColor = Color(0xFF0F1A17)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp)) {
                Text("Countries met", style = BlinkTypography.headlineMedium, color = Fog)
                Spacer(Modifier.height(8.dp))
                if (engagement.countriesMet.isEmpty()) {
                    Text("Chat people around the world to fill your map.", color = Mist)
                } else {
                    engagement.countriesMet.sorted().forEach {
                        Text("• $it", color = Fog, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Badges: ${engagement.badges.joinToString { it.title }.ifBlank { "none yet" }}", color = Mist)
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showQuestSheet) {
        ModalBottomSheet(onDismissRequest = { showQuestSheet = false }, containerColor = Color(0xFF0F1A17)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp)) {
                Text("Daily quests", style = BlinkTypography.headlineMedium, color = Fog)
                Spacer(Modifier.height(12.dp))
                engagement.quests.forEach { q ->
                    Text(q.id.title, color = Fog)
                    Text("${q.progress}/${q.id.target}", color = Mist)
                    if (q.completed && !q.claimed) {
                        TextButton(onClick = { onClaimQuest(q.id) }) {
                            Text("Claim ${q.id.rewardCoins} coins", color = Signal)
                        }
                    } else if (q.claimed) {
                        Text("Claimed", color = SignalDim)
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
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
private fun DropdownField(
    label: String,
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(Color(0x22121C19), RoundedCornerShape(14.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                .clickable(onClick = onExpand)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = BlinkTypography.bodyLarge, color = Fog)
            Icon(Icons.Default.ExpandMore, null, tint = Mist)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = Modifier.background(Ink)) {
            content()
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
    Box(
        modifier = modifier
            .height(46.dp)
            .background(if (selected) Signal.copy(alpha = 0.2f) else Color(0x22121C19), RoundedCornerShape(14.dp))
            .border(1.dp, if (selected) Signal else Color(0x33FFFFFF), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) Signal else Fog, style = BlinkTypography.bodyMedium, textAlign = TextAlign.Center)
    }
}
