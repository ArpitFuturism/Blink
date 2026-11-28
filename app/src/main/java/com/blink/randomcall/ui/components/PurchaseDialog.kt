package com.blink.randomcall.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.blink.randomcall.billing.SubscriptionPack
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal

@Composable
fun PurchaseDialog(
    pack: SubscriptionPack,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink,
        titleContentColor = Fog,
        textContentColor = Mist,
        title = {
            Text(pack.title, style = BlinkTypography.headlineMedium)
        },
        text = {
            Column {
                Text(
                    text = pack.description,
                    style = BlinkTypography.bodyLarge,
                    color = Mist
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "₹${pack.priceInr} for ${pack.matches} matches",
                    style = BlinkTypography.labelLarge,
                    color = Signal
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Signal,
                    contentColor = Ink
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pay ₹${pack.priceInr}", style = BlinkTypography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not now", color = Mist)
            }
        }
    )
}
