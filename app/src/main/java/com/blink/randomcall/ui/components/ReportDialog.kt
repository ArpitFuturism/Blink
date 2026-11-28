package com.blink.randomcall.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.blink.randomcall.safety.ReportReason
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal

@Composable
fun ReportDialog(
    onSubmit: (ReportReason) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(ReportReason.Harassment) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink,
        title = { Text("Report user", style = BlinkTypography.headlineMedium, color = Fog) },
        text = {
            Column {
                Text(
                    "Reports go to the moderation queue. Repeat offenders are banned automatically and escalated for human review.",
                    style = BlinkTypography.bodyMedium,
                    color = Mist
                )
                Spacer(modifier = Modifier.height(12.dp))
                ReportReason.entries.forEach { reason ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = reason }
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(
                            selected = selected == reason,
                            onClick = { selected = reason },
                            colors = RadioButtonDefaults.colors(selectedColor = Signal)
                        )
                        Text(reason.label, color = Fog, style = BlinkTypography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(selected) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Ink)
            ) {
                Text("Report & disconnect", style = BlinkTypography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Mist)
            }
        }
    )
}
