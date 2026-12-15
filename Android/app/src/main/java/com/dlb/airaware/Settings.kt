package com.dlb.airaware

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(model: AppModel, requestBluetooth: (then: () -> Unit) -> Unit) {
    val sensor = model.sensor
    val limit by model.sensorLimit.state.collectAsState()
    val sensorAlerts by model.sensorAlerts.state.collectAsState()
    val cityAlerts by model.cityAlerts.state.collectAsState()
    val useLocation by model.useLocation.state.collectAsState()
    val cityName by model.cityName.state.collectAsState()
    var alertsBlocked by remember { mutableStateOf(false) }

    // Stop scanning when leaving the screen.
    DisposableEffect(Unit) { onDispose { sensor.stopScan() } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle("Settings")

        SensorSection(model, requestBluetooth)

        AppCard {
            SectionTitle("Alerts")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Alert above", style = MaterialTheme.typography.bodyLarge)
                Text("$limit", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            Slider(value = limit.toFloat(), valueRange = 100f..900f,
                onValueChange = { model.sensorLimit.value = (it / 10).roundToInt() * 10 })
            SwitchRow("Sensor alerts", sensorAlerts) { model.sensorAlerts.value = it }
            SwitchRow("City alerts (AQI above 150)", cityAlerts) { model.cityAlerts.value = it }
            TextButton(onClick = { alertsBlocked = !model.sendTestAlert() }) { Text("Send a test alert") }
            if (alertsBlocked) {
                Text("Alerts are turned off. Allow notifications for AirAware in Android Settings.",
                    style = MaterialTheme.typography.bodySmall, color = AirLevel.Unhealthy.color)
            }
            Text("The sensor number runs from 0 to 1023 and is not an AQI. Note its value in clean air and set the limit well above it. The device's red light always uses 400.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp))
        }

        AppCard {
            SectionTitle("Location")
            SwitchRow("Use my location", useLocation) { model.useLocation.value = it; model.refresh() }
            if (!useLocation) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { menu = true }) { Text("City: $cityName ▾") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        City.all.forEach { city ->
                            DropdownMenuItem(text = { Text(city.name) }, onClick = {
                                menu = false
                                model.cityName.value = city.name
                                model.refresh()
                            })
                        }
                    }
                }
            }
        }

        AppCard {
            SectionTitle("Data")
            val uri = LocalUriHandler.current
            listOf("Air quality: Open-Meteo" to "https://open-meteo.com",
                "Model: Copernicus CAMS" to "https://atmosphere.copernicus.eu",
                "Advice: AirNow" to "https://www.airnow.gov").forEach { (label, url) ->
                Text(label, Modifier.fillMaxWidth().clickable { uri.openUri(url) }.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun SensorSection(model: AppModel, requestBluetooth: (then: () -> Unit) -> Unit) {
    val sensor = model.sensor
    val state by sensor.state.collectAsState()
    val found by sensor.found.collectAsState()
    val name by sensor.deviceName.collectAsState()
    val value by sensor.value.collectAsState()

    AppCard {
        SectionTitle("Sensor")
        when (state) {
            SensorManager.State.Off -> {
                Text("Bluetooth is off. Turn it on, then try again.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { requestBluetooth { sensor.scan() } }) { Text("Find my sensor") }
            }
            SensorManager.State.NoPermission -> {
                Text("Allow Nearby devices for AirAware in Android Settings.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { requestBluetooth { sensor.scan() } }) { Text("Try again") }
            }
            SensorManager.State.Idle ->
                TextButton(onClick = { requestBluetooth { sensor.scan() } }) { Text("Find my sensor") }
            SensorManager.State.Scanning -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Searching…", style = MaterialTheme.typography.bodyLarge)
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                found.forEach { item ->
                    TextButton(onClick = { sensor.connect(item) }) {
                        Text(if (item.classic) "🔗 ${item.name} (paired, HC-05 style)" else "📡 ${item.name} (Bluetooth LE)")
                    }
                }
                TextButton(onClick = { sensor.stopScan() }) { Text("Stop") }
            }
            SensorManager.State.Connecting, SensorManager.State.Connected -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name ?: "Sensor", style = MaterialTheme.typography.bodyLarge)
                    Text(if (state == SensorManager.State.Connected) "Connected" else "Connecting…",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { sensor.forget() }) { Text("Forget this sensor", color = AirLevel.Unhealthy.color) }
            }
            SensorManager.State.Demo -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Demo sensor", style = MaterialTheme.typography.bodyLarge)
                Text(value?.toString() ?: "–", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state == SensorManager.State.Connected) {
            val calibrated by sensor.isCalibrated.collectAsState()
            var notReady by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { notReady = !sensor.calibrate() }) { Text("Calibrate in clean air") }
                if (calibrated) TextButton(onClick = { sensor.resetCalibration() }) { Text("Reset") }
            }
            Text(if (notReady) "Wait for a steady reading first." else if (calibrated) "Calibrated: clean air now reads about $CLEAN_AIR."
                else "Go outside or open a window, wait a few minutes after power-on, then tap. Do this once in a while.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow("Demo sensor", state == SensorManager.State.Demo) { if (it) sensor.startDemo() else sensor.stopDemo() }
        Text("Works with an HC-05 (pair it in Android Settings first, PIN 1234 or 0000) or an HM-10 (Bluetooth LE). Demo plays made-up readings so you can show the app without the device.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
