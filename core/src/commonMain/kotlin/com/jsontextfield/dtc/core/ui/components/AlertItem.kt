package com.jsontextfield.dtc.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp.Companion.Hairline
import androidx.compose.ui.unit.dp
import com.jsontextfield.dtc.core.data.ITransitRepository
import com.jsontextfield.dtc.core.entities.Alert
import com.jsontextfield.dtc.core.entities.getFullSubject
import com.jsontextfield.dtc.core.ui.SquircleShape
import com.jsontextfield.dtc.core.ui.TimeFormat
import org.koin.compose.koinInject


@Composable
fun AlertItem(
    alert: Alert,
    timeFormat: TimeFormat = TimeFormat.RELATIVE,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val language = Locale.current.language
    val fontScale = LocalDensity.current.fontScale
    val transitRepository = koinInject<ITransitRepository>()
    var routeColors by remember(alert.affectedLines) { mutableStateOf<Map<String, Color>>(emptyMap()) }
    var routeTextColors by remember(alert.affectedLines) { mutableStateOf<Map<String, Color>>(emptyMap()) }
    LaunchedEffect(alert.affectedLines) {
        val colors = mutableMapOf<String, Color>()
        val textColors = mutableMapOf<String, Color>()
        for (line in alert.affectedLines) {
            colors[line] = transitRepository.getRouteColor(line)
            textColors[line] = transitRepository.getRouteTextColor(line)
        }
        routeColors = colors
        routeTextColors = textColors
    }
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = Hairline,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .2f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier
                        .weight(10 / 12f),
                ) {
                    Text(
                        text = alert.getFullSubject(language),
                        modifier = Modifier
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (line in alert.affectedLines) {
                            val routeColor = routeColors[line] ?: Color.Gray
                            val routeTextColor = routeTextColors[line] ?: Color.White
                            TripCodeBox(
                                tripCode = line,
                                textColor = routeTextColor,
                                modifier = Modifier
                                    .size((MaterialTheme.typography.titleMedium.fontSize.value * fontScale * 2).dp)
                                    .background(
                                        color = routeColor,
                                        shape = SquircleShape,
                                    )
                            )
                        }
                    }
                }
                if (!alert.isRead) {
                    Badge()
                }
            }
            Text(
                text = alert.getAnnotatedBody(language, MaterialTheme.colorScheme.primary),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}