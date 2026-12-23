package com.jsontextfield.dtc.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign

@Composable
fun TripCodeBox(
    tripCode: String,
    modifier: Modifier = Modifier,
    textColor: Color? = null,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
    ) {
        Text(
            text = tripCode,
            style = textStyle.copy(
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = textColor ?: Color.White,
            ),
        )
    }
}