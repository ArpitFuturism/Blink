package com.blink.randomcall.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blink.randomcall.ui.theme.BlinkTypography
import com.blink.randomcall.ui.theme.Ember
import com.blink.randomcall.ui.theme.Fog
import com.blink.randomcall.ui.theme.Ink
import com.blink.randomcall.ui.theme.Mist
import com.blink.randomcall.ui.theme.Signal

@Composable
fun AgeGateScreen(
    error: String?,
    onSubmit: (year: Int, month: Int, day: Int, attested: Boolean) -> Unit
) {
    var year by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf("") }
    var attested by rememberSaveable { mutableStateOf(false) }
    var consentCapture by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("BLINK", style = BlinkTypography.displayLarge, color = Fog)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "18+ only. Age assurance is required before you can match.",
            style = BlinkTypography.bodyLarge,
            color = Mist,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(28.dp))
        Text("Date of birth", style = BlinkTypography.bodyMedium, color = Mist)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DobField("DD", day, Modifier.weight(1f)) { day = it.filter(Char::isDigit).take(2) }
            DobField("MM", month, Modifier.weight(1f)) { month = it.filter(Char::isDigit).take(2) }
            DobField("YYYY", year, Modifier.weight(1.4f)) { year = it.filter(Char::isDigit).take(4) }
        }
        Spacer(modifier = Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(
                checked = attested,
                onCheckedChange = { attested = it },
                colors = CheckboxDefaults.colors(checkedColor = Signal, uncheckedColor = Mist)
            )
            Text(
                text = "I confirm I am 18 years or older.",
                style = BlinkTypography.bodyMedium,
                color = Fog,
                modifier = Modifier.weight(1f)
            )
        }
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            Checkbox(
                checked = consentCapture,
                onCheckedChange = { consentCapture = it },
                colors = CheckboxDefaults.colors(checkedColor = Signal, uncheckedColor = Mist)
            )
            Text(
                text = "I understand screenshots/recording are blocked. Capture is not allowed without clear mutual consent and may end the call.",
                style = BlinkTypography.bodyMedium,
                color = Fog,
                modifier = Modifier.weight(1f)
            )
        }
        if (!error.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(error, style = BlinkTypography.bodyMedium, color = Ember, textAlign = TextAlign.Center)
        }
        Spacer(modifier = Modifier.height(22.dp))
        Button(
            onClick = {
                val y = year.toIntOrNull()
                val m = month.toIntOrNull()
                val d = day.toIntOrNull()
                if (y == null || m == null || d == null) return@Button
                onSubmit(y, m, d, attested && consentCapture)
            },
            enabled = attested && consentCapture && year.length == 4 && month.isNotBlank() && day.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Ink)
        ) {
            Text("Continue", style = BlinkTypography.labelLarge)
        }
    }
}

@Composable
private fun DobField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Fog,
            unfocusedTextColor = Fog,
            focusedBorderColor = Signal,
            unfocusedBorderColor = Mist,
            focusedLabelColor = Signal,
            unfocusedLabelColor = Mist,
            cursorColor = Signal
        )
    )
}
