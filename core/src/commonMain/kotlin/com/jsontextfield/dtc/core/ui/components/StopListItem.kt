package com.jsontextfield.dtc.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jsontextfield.dtc.core.entities.Stop
import com.jsontextfield.dtc.core.ui.SquircleShape
import dtc.core.generated.resources.Res
import dtc.core.generated.resources.favourite
import dtc.core.generated.resources.round_star_24
import dtc.core.generated.resources.round_star_border_24
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.E

@Composable
fun StopListItem(
    stop: Stop,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    showRoutes: Boolean = false,
    onFavouriteClick: () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .background(
                color =
                    if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else if (!stop.isEnabled) {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
            )
            .padding(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stop.name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color =
                    if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else if (!stop.isEnabled) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = .5f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (code in stop.code.split(",")) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.background(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(4.dp),
                        ).padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                for (type in stop.types) {
                    Text(
                        text = stringResource(type.stringResId),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.background(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(4.dp),
                        ).padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
            if (showRoutes && stop.routes.isNotEmpty()) {
                val fontScale = LocalDensity.current.fontScale
                val routeTextStyle = MaterialTheme.typography.labelSmall
                val badgeSize = (routeTextStyle.fontSize.value * fontScale * E).dp
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (route in stop.routes) {
                        TripCodeBox(
                            tripCode = route.code,
                            textColor = route.textColor,
                            textStyle = routeTextStyle,
                            modifier = Modifier
                                .size(badgeSize)
                                .background(
                                    color = route.color,
                                    shape = SquircleShape,
                                )
                        )
                    }
                }
            }
        }

        IconButton(onFavouriteClick) {
            Icon(
                if (stop.isFavourite) {
                    painterResource(Res.drawable.round_star_24)
                } else {
                    painterResource(Res.drawable.round_star_border_24)
                },
                contentDescription = stringResource(Res.string.favourite),
                tint =
                    if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else if (!stop.isEnabled) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = .5f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
            )
        }
    }
}