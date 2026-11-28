package com.blink.randomcall

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blink.randomcall.billing.SubscriptionPack
import com.blink.randomcall.engagement.CoinPrices
import com.blink.randomcall.model.InterestPreference
import com.blink.randomcall.ui.components.PostCallSheet
import com.blink.randomcall.ui.components.PurchaseDialog
import com.blink.randomcall.ui.components.ReportDialog
import com.blink.randomcall.ui.screens.AgeGateScreen
import com.blink.randomcall.ui.screens.CallScreen
import com.blink.randomcall.ui.screens.HomeScreen
import com.blink.randomcall.ui.theme.BlinkTheme
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal
import com.blink.randomcall.viewmodel.CallPhase
import com.blink.randomcall.viewmodel.CallViewModel
import com.blink.randomcall.viewmodel.PaywallReason
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState

class MainActivity : ComponentActivity() {

    private val viewModel: CallViewModel by viewModels()

    private val screenCaptureCallback: Activity.ScreenCaptureCallback? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Activity.ScreenCaptureCallback { viewModel.onScreenCaptureAttempt() }
        } else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()
        setContent {
            BlinkTheme { BlinkApp(viewModel) }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                screenCaptureCallback?.let { registerScreenCaptureCallback(mainExecutor, it) }
            } catch (_: SecurityException) {
            }
        }
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                screenCaptureCallback?.let { unregisterScreenCaptureCallback(it) }
            } catch (_: Exception) {
            }
        }
        super.onStop()
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun BlinkApp(viewModel: CallViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val permissionList = buildList {
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val permissions = rememberMultiplePermissionsState(permissionList)

    when {
        !state.ageVerified -> {
            AgeGateScreen(
                error = state.ageError,
                onSubmit = viewModel::submitAgeAssurance
            )
        }
        !permissions.allPermissionsGranted -> {
            PermissionGate(onRequest = { permissions.launchMultiplePermissionRequest() })
        }
        state.phase == CallPhase.Idle -> {
            HomeScreen(
                balances = state.balances,
                engagement = state.engagement,
                presence = state.presence,
                language = state.language,
                onLanguageChange = viewModel::setLanguage,
                onPurchase = viewModel::purchase,
                onBuyCoins = viewModel::buyCoins,
                onBoost = viewModel::activateBoost,
                onSeasonPass = viewModel::buySeasonPass,
                onClaimQuest = viewModel::claimQuest,
                onStart = { gender, interest, language ->
                    viewModel.startMatching(gender, interest, language)
                }
            )
        }
        state.phase == CallPhase.PostCall -> {
            // Keep a dark backdrop while post-call sheet is shown
            Box(Modifier.fillMaxSize().background(Ink))
            PostCallSheet(
                peerCountry = state.peerCountry,
                onLike = { viewModel.ratePeer(true) },
                onDislike = { viewModel.ratePeer(false) },
                onAddFriend = viewModel::sendFriendRequest,
                onDone = viewModel::finishPostCall,
                onRematch = {
                    val g = state.myGender
                    if (g != null) {
                        val interest = InterestPreference.fromWire(state.engagement.lastInterest)
                        viewModel.finishPostCall()
                        viewModel.startMatching(g, interest, state.language)
                    } else {
                        viewModel.finishPostCall()
                    }
                }
            )
        }
        else -> {
            CallScreen(
                state = state,
                onRenderersReady = viewModel::bindRenderers,
                onToggleMic = viewModel::toggleMic,
                onToggleCam = viewModel::toggleCamera,
                onSwitchCamera = viewModel::switchCamera,
                onNext = viewModel::nextPartner,
                onEnd = viewModel::endCall,
                onReport = viewModel::openReportDialog,
                onBlock = viewModel::blockPeer,
                onSendGift = viewModel::sendGift
            )
        }
    }

    when (state.paywall) {
        PaywallReason.Preference -> PurchaseDialog(
            pack = SubscriptionPack.Preference,
            onConfirm = { viewModel.purchase(SubscriptionPack.Preference) },
            onDismiss = viewModel::dismissPaywall
        )
        PaywallReason.HideVideo -> PurchaseDialog(
            pack = SubscriptionPack.HideVideo,
            onConfirm = { viewModel.purchase(SubscriptionPack.HideVideo) },
            onDismiss = viewModel::dismissPaywall
        )
        PaywallReason.Coins, PaywallReason.Boost, PaywallReason.SeasonPass -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissPaywall,
                containerColor = Ink,
                title = { Text("Need more coins", color = Fog) },
                text = {
                    Text(
                        "Boost ₹${CoinPrices.BOOST} coins · Season ₹${CoinPrices.SEASON_PASS} · or buy a coin pack.",
                        color = Mist
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.buyCoins(true) }) {
                        Text("Buy coins", color = Signal)
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissPaywall) {
                        Text("Not now", color = Mist)
                    }
                }
            )
        }
        null -> Unit
    }

    if (state.showReportDialog) {
        ReportDialog(
            onSubmit = viewModel::reportPeer,
            onDismiss = viewModel::dismissReportDialog
        )
    }

    state.pendingFriendFrom?.let {
        AlertDialog(
            onDismissRequest = viewModel::dismissFriendRequest,
            containerColor = Ink,
            title = { Text("Friend request", color = Fog) },
            text = { Text("Someone wants to stay connected.", color = Mist) },
            confirmButton = {
                TextButton(onClick = viewModel::acceptFriendRequest) {
                    Text("Accept", color = Signal)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissFriendRequest) {
                    Text("Ignore", color = Mist)
                }
            }
        )
    }
}

@Composable
private fun PermissionGate(onRequest: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Ink).padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("BLINK", style = BlinkTypography.displayLarge, color = Fog)
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "Camera, mic, location, and notifications keep matching fast and safe.",
                style = BlinkTypography.bodyLarge,
                color = Mist,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onRequest,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Ink)
            ) {
                Text("Allow permissions", style = BlinkTypography.labelLarge)
            }
        }
    }
}
