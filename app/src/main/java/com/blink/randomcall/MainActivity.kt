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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blink.randomcall.billing.SubscriptionPack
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
            Activity.ScreenCaptureCallback {
                viewModel.onScreenCaptureAttempt()
            }
        } else {
            null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Block screenshots / screen recording of call UI without consent pathway.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()
        setContent {
            BlinkTheme {
                BlinkApp(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenCaptureCallback?.let { registerScreenCaptureCallback(mainExecutor, it) }
        }
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            screenCaptureCallback?.let { unregisterScreenCaptureCallback(it) }
        }
        super.onStop()
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun BlinkApp(viewModel: CallViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val permissions = rememberMultiplePermissionsState(
        listOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    )

    when {
        !state.ageVerified -> {
            AgeGateScreen(
                error = state.ageError,
                onSubmit = { year, month, day, attested ->
                    viewModel.submitAgeAssurance(year, month, day, attested)
                }
            )
        }
        !permissions.allPermissionsGranted -> {
            PermissionGate(
                onRequest = { permissions.launchMultiplePermissionRequest() }
            )
        }
        state.phase == CallPhase.Idle -> {
            HomeScreen(
                balances = state.balances,
                onPurchase = viewModel::purchase,
                onStart = { gender, interest ->
                    viewModel.startMatching(gender, interest)
                }
            )
        }
        else -> {
            CallScreen(
                state = state,
                onRenderersReady = { local, remote ->
                    viewModel.bindRenderers(local, remote)
                },
                onToggleMic = viewModel::toggleMic,
                onToggleCam = viewModel::toggleCamera,
                onSwitchCamera = viewModel::switchCamera,
                onNext = viewModel::nextPartner,
                onEnd = viewModel::endCall,
                onReport = viewModel::openReportDialog,
                onBlock = viewModel::blockPeer
            )
        }
    }

    val pack = when (state.paywall) {
        PaywallReason.Preference -> SubscriptionPack.Preference
        PaywallReason.HideVideo -> SubscriptionPack.HideVideo
        null -> null
    }
    if (pack != null) {
        PurchaseDialog(
            pack = pack,
            onConfirm = { viewModel.purchase(pack) },
            onDismiss = viewModel::dismissPaywall
        )
    }

    if (state.showReportDialog) {
        ReportDialog(
            onSubmit = viewModel::reportPeer,
            onDismiss = viewModel::dismissReportDialog
        )
    }
}

@Composable
private fun PermissionGate(onRequest: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "BLINK",
                style = BlinkTypography.displayLarge,
                color = Fog
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Camera, microphone, and location access are needed for video calls.",
                style = BlinkTypography.bodyLarge,
                color = Mist,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onRequest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Signal,
                    contentColor = Ink
                )
            ) {
                Text("Allow camera, mic & location", style = BlinkTypography.labelLarge)
            }
        }
    }
}
