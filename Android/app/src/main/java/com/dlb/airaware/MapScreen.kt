package com.dlb.airaware

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Uzbekistan's bounding box. Cities are plotted by coordinates, so no map tiles or API key are needed.
private const val LON_MIN = 55.5
private const val LON_MAX = 74.0
private const val LAT_MIN = 36.5
private const val LAT_MAX = 45.5

@Composable
fun MapScreen(model: AppModel) {
    val cities by model.cities.collectAsState()
    val failed by model.citiesFailed.collectAsState()
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { model.loadCities() }

    val current = cities.firstOrNull { it.city.name == selected }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle("Air quality map")

        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(((LON_MAX - LON_MIN) / (LAT_MAX - LAT_MIN)).toFloat())) {
                val density = LocalDensity.current
                val bubble = 36.dp
                val half = with(density) { (bubble / 2).toPx() }
                val w = with(density) { maxWidth.toPx() }
                val h = with(density) { maxHeight.toPx() }
                cities.forEach { item ->
                    val x = ((item.city.longitude - LON_MIN) / (LON_MAX - LON_MIN) * w).toFloat() - half
                    val y = ((LAT_MAX - item.city.latitude) / (LAT_MAX - LAT_MIN) * h).toFloat() - half
                    val isSelected = selected == item.city.name
                    Box(
                        Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                            .size(if (isSelected) 42.dp else bubble)
                            .clip(CircleShape)
                            .background(item.level.color)
                            .border(if (isSelected) 3.dp else 1.5.dp, Color.White, CircleShape)
                            .semantics { contentDescription = "${item.city.name}, AQI ${item.aqi}, ${item.level.title}" }
                            .clickable { selected = item.city.name },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${item.aqi}", color = item.level.onColor, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        AppCard {
            when {
                current != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(current.level.color))
                    Column {
                        Text(current.city.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("${current.level.title} · AQI ${current.aqi} · PM2.5 ${display(current.pm25)} µg/m³",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                failed && cities.isEmpty() -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Couldn't load the cities.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { model.loadCities() }) { Text("Try again") }
                }
                else -> Text(if (cities.isEmpty()) "Loading cities…" else "Tap a city to see its air quality.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

        // The same data as a list, easier to read than bubbles for neighbouring cities.
        if (cities.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                Column {
                    cities.sortedByDescending { it.aqi }.forEachIndexed { i, item ->
                        Row(Modifier.fillMaxWidth().clickable { selected = item.city.name }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(item.level.color))
                            Text(item.city.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(item.level.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${item.aqi}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        if (i < cities.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp))
                    }
                }
            }
        }
    }
}
