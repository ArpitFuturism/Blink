package com.blink.randomcall.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostCallSheet(
    peerCountry: String?,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onAddFriend: () -> Unit,
    onDone: () -> Unit,
    onRematch: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDone,
        containerColor = Color(0xFF0F1A17)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(24.dp)
        ) {
            Text("How was that chat?", style = BlinkTypography.headlineMedium, color = Fog)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = peerCountry?.let { "You met someone from $it" } ?: "Rate to improve future matches",
                style = BlinkTypography.bodyMedium,
                color = Mist
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onLike,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Ink),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("👍 Like") }
                Button(
                    onClick = onDislike,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF24302C), contentColor = Fog),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("👎 Skip") }
            }
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(onClick = onAddFriend) {
                Text("Add friend", color = Signal)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onRematch,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Ink),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Find next", style = BlinkTypography.labelLarge) }
            TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text("Home", color = Mist)
            }
        }
    }
}
