package com.dlb.airaware

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Brand = Color(0xFF2E8545)

val AirLevel.color: Color
    get() = when (this) {
        AirLevel.Good -> Color(0xFF38943F)
        AirLevel.Moderate -> Color(0xFFE3AD14)
        AirLevel.Sensitive -> Color(0xFFED7D21)
        AirLevel.Unhealthy -> Color(0xFFD63330)
        AirLevel.VeryUnhealthy -> Color(0xFF8C459E)
        AirLevel.Hazardous -> Color(0xFF8F1A33)
    }

/** Text that stays readable on top of [color]. */
val AirLevel.onColor: Color
    get() = if (this == AirLevel.Moderate || this == AirLevel.Sensitive) Color.Black else Color.White

val SensorLevel.color: Color
    get() = when (this) {
        SensorLevel.Clean -> AirLevel.Good.color
        SensorLevel.Rising -> AirLevel.Moderate.color
        SensorLevel.Bad -> AirLevel.Unhealthy.color
    }

@Composable
fun AirAwareTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF6CC283), background = Color(0xFF000000), surface = Color(0xFF1C1C1E))
    } else {
        lightColorScheme(primary = Brand, background = Color(0xFFF2F2F7), surface = Color.White)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), content = content)
    }
}
