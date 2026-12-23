package com.jsontextfield.dtc.core.entities

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.jsontextfield.dtc.core.ui.StopType

@Immutable
data class StopRoute(
    val code: String,
    val color: Color = Color.Gray,
    val textColor: Color = Color.White,
)

val stopRouteComparator: Comparator<StopRoute> = compareBy(
    { it.code.toIntOrNull() == null },
    { it.code.toIntOrNull() ?: 0 },
    { it.code },
)

@Immutable
data class Stop(
    val name: String,
    val code: String,
    val types: Set<StopType> = emptySet(),
    val routes: List<StopRoute> = emptyList(),
    val isEnabled: Boolean = true,
    val isFavourite: Boolean = false,
)
