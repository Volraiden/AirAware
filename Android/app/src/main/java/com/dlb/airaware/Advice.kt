package com.dlb.airaware

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AdviceScreen(model: AppModel) {
    val air by model.air.collectAsState()
    val place by model.place.collectAsState()
    val error by model.errorText.collectAsState()
    val reading by model.sensor.value.collectAsState()
    val state by model.sensor.state.collectAsState()
    val limit by model.sensorLimit.state.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle("Advice")
        if ((reading ?: 0) > limit) SensorWarning(limit, demo = state == SensorManager.State.Demo)

        val snapshot = air
        if (snapshot != null) {
            val level = snapshot.level
            Surface(shape = RoundedCornerShape(16.dp), color = level.color, contentColor = level.onColor) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$place · AQI ${snapshot.aqi}", style = MaterialTheme.typography.titleSmall)
                    Text(level.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(level.summary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            AppCard {
                Text("Mask for outdoor city air", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text(level.maskTitle, style = MaterialTheme.typography.titleSmall)
                if (level >= AirLevel.Sensitive) {
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MaskRow("✅", "FFP2, N95 or KN95", "Filters fine dust. Must seal around nose and cheeks.")
                        MaskRow("➖", "Surgical mask", "Leaks at the sides. Only a little protection.")
                        MaskRow("❌", "Cloth mask or scarf", "Doesn't stop PM2.5.")
                    }
                }
            }
            AppCard {
                Text("What to do", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                ActionList(level)
            }
        } else {
            AppCard { Text(error ?: "Loading advice for your location…", style = MaterialTheme.typography.bodyMedium) }
        }

        Text("All levels", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp))
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column {
                AirLevel.entries.forEach { level ->
                    LevelRow(level, isCurrent = level == air?.level)
                    if (level != AirLevel.Hazardous) HorizontalDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
        Text("Based on US EPA AirNow guidance. General information, not medical advice.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SensorWarning(limit: Int, demo: Boolean) {
    Surface(shape = RoundedCornerShape(16.dp), color = AirLevel.Unhealthy.color, contentColor = androidx.compose.ui.graphics.Color.White) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("⚠️ ${if (demo) "Demo: your sensor" else "Your sensor"} is above $limit",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("It is detecting smoke, fumes or gases right where you are.", style = MaterialTheme.typography.bodyMedium)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("1. Move away from the source.", style = MaterialTheme.typography.bodyMedium)
                Text("2. Indoors: open windows, if the air outside is cleaner.", style = MaterialTheme.typography.bodyMedium)
                Text("3. Smoke or dust: put on an FFP2 or N95.", style = MaterialTheme.typography.bodyMedium)
                Text("4. Smell gas? Don't touch switches. Leave, then call emergency services.", style = MaterialTheme.typography.bodyMedium)
            }
            Text("FFP2 and N95 masks stop particles, not gases.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MaskRow(icon: String, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(icon, fontSize = 18.sp)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ActionList(level: AirLevel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        level.actions.forEach { item ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(item.icon, Modifier.width(26.dp), fontSize = 18.sp)
                Text(item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun LevelRow(level: AirLevel, isCurrent: Boolean) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.clickable { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(level.color))
            Text(level.title, style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
            if (isCurrent) Text("Now", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(level.rangeText, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (open) "⌃" else "⌄", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("😷", Modifier.width(26.dp), fontSize = 18.sp)
                    Text(level.maskTitle, style = MaterialTheme.typography.titleSmall)
                }
                ActionList(level)
            }
        }
    }
}
