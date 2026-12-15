package com.dlb.airaware

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.min

@Composable
fun ScreenTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: AppModel) {
    val air by model.air.collectAsState()
    val place by model.place.collectAsState()
    val loading by model.loading.collectAsState()
    val error by model.errorText.collectAsState()

    PullToRefreshBox(isRefreshing = loading, onRefresh = { model.refresh() }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenTitle("AirAware")
            Text("📍 $place", style = MaterialTheme.typography.titleSmall)

            error?.let { AppCard { Text("⚠️ $it", style = MaterialTheme.typography.bodyMedium) } }

            AQIGauge(air?.aqi, Modifier.align(Alignment.CenterHorizontally).size(210.dp))

            air?.level?.let { level ->
                AppCard(Modifier.clickable { model.tab.value = AppTab.Advice }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (level.needsMask) "😷" else "✅", fontSize = 22.sp)
                        Text(level.summary, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp)
                    }
                }
            }

            SensorCard(model)
            MetricsGrid(air)
            SensorTrendCard(model)
            TrendCard(air?.trend.orEmpty())

            air?.let {
                val time = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(it.fetchedAtMs).atZone(ZoneId.systemDefault()))
                Text("City data updated $time · Open-Meteo / CAMS",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun AQIGauge(aqi: Int?, modifier: Modifier = Modifier) {
    val sweep = 0.78f
    val level = aqi?.let { AirLevel.of(it) }

    /** Every band gets an equal share of the ring, so low values stay visible. */
    val target = if (aqi == null || level == null) 0f else {
        val inside = ((aqi - level.low).toFloat() / (level.high - level.low)).coerceIn(0f, 1f)
        (level.ordinal + inside) / AirLevel.entries.size
    }
    val fraction by animateFloatAsState(target, label = "gauge")
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val description = if (aqi == null || level == null) "Loading air quality" else "Air quality index $aqi, ${level.title}"

    Box(modifier.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(16.dp)) {
            val stroke = Stroke(16.dp.toPx(), cap = StrokeCap.Round)
            val inset = stroke.width / 2
            val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
            val start = 90f + (1 - sweep) * 180f
            drawArc(track, start, sweep * 360f, false, Offset(inset, inset), arcSize, style = stroke)
            if (level != null) {
                drawArc(level.color, start, sweep * 360f * max(fraction, 0.02f), false, Offset(inset, inset), arcSize, style = stroke)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 30.dp)) {
            Text(level?.gaugeTitle ?: "Loading", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1)
            Text(if (aqi == null) "AQI –" else "AQI $aqi", style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SensorCard(model: AppModel) {
    val sensor = model.sensor
    val state by sensor.state.collectAsState()
    val value by sensor.value.collectAsState()
    val warming by sensor.warmingUp.collectAsState()
    val limit by model.sensorLimit.state.collectAsState()

    AppCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (state == SensorManager.State.Demo) "📟 Your sensor (demo)" else "📟 Your sensor",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            value?.let {
                val level = SensorLevel.of(it, limit)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(level.color))
                    Text(level.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        val reading = value
        if (reading != null) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$reading", fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text("alert above $limit", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SensorBar(reading, limit)
            if (reading > limit) {
                Spacer(Modifier.height(8.dp))
                Text("Bad air around you. Put on a mask and move to fresh air.",
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = AirLevel.Unhealthy.color)
            }
        } else {
            Text(
                when {
                    state == SensorManager.State.Off -> "Bluetooth is off. Turn it on to use your sensor."
                    state == SensorManager.State.NoPermission -> "AirAware isn't allowed to use Bluetooth. Change this in Android Settings."
                    state == SensorManager.State.Idle -> "Measure the air right where you are with the AirAware device."
                    state == SensorManager.State.Scanning -> "Looking for your sensor…"
                    state == SensorManager.State.Connecting -> "Waiting for your sensor. Check it is switched on and nearby."
                    warming -> "Connected. The sensor is warming up…"
                    else -> "Connected. Waiting for the first reading…"
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state == SensorManager.State.Idle || state == SensorManager.State.NoPermission || state == SensorManager.State.Off) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { model.tab.value = AppTab.Settings }) { Text("Connect sensor") }
            }
        }
    }
}

@Composable
fun SensorBar(value: Int, limit: Int) {
    val fill = SensorLevel.of(value, limit).color
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val marker = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    Canvas(Modifier.fillMaxWidth().height(16.dp).padding(vertical = 4.dp)) {
        val r = size.height / 2
        drawRoundRect(track, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        drawRoundRect(fill, size = Size(max(8.dp.toPx(), size.width * value / 1023f), size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        val x = size.width * limit / 1023f
        drawLine(marker, Offset(x, -4.dp.toPx()), Offset(x, size.height + 4.dp.toPx()), strokeWidth = 2.dp.toPx())
    }
}

@Composable
fun MetricsGrid(air: AirSnapshot?) {
    val tiles = listOf(
        Triple("PM2.5", display(air?.pm25), "µg/m³"), Triple("PM10", display(air?.pm10), "µg/m³"),
        Triple("CO₂", display(air?.co2ppm), "ppm"), Triple("NO₂", display(air?.no2ppb), "ppb"),
        Triple("Temp", display(air?.temperature), "°C"), Triple("Humidity", display(air?.humidity), "%"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, value, unit) ->
                    Surface(Modifier.weight(1f).semantics { contentDescription = "$name $value $unit" },
                        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrendCard(points: List<TrendPoint>) {
    AppCard {
        Text("PM2.5, last 24 hours", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        if (points.size < 2) {
            Text("No trend yet", Modifier.fillMaxWidth().height(120.dp), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@AppCard
        }
        val brand = MaterialTheme.colorScheme.primary
        val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
        val top = max(points.maxOf { it.pm25 }, 10.0)
        Row {
            Column(Modifier.height(140.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("${top.toInt()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                val t0 = points.first().epochSeconds.toFloat()
                val span = max(points.last().epochSeconds - points.first().epochSeconds, 1L).toFloat()
                fun x(p: TrendPoint) = (p.epochSeconds - t0) / span * size.width
                fun y(p: TrendPoint) = size.height - (min(p.pm25, top) / top).toFloat() * size.height
                drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height))
                drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f))
                val line = Path().apply {
                    moveTo(x(points.first()), y(points.first()))
                    points.drop(1).forEach { lineTo(x(it), y(it)) }
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(brand.copy(alpha = 0.25f), brand.copy(alpha = 0.02f))))
                drawPath(line, brand, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(points.first(), points[points.size / 2], points.last()).forEach {
                Text(fmt.format(Instant.ofEpochSecond(it.epochSeconds)), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SensorTrendCard(model: AppModel) {
    val points by model.sensorHistory.collectAsState()
    val limit by model.sensorLimit.state.collectAsState()
    if (points.size < 2) return
    AppCard {
        Text("Your sensor, last 24 hours", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        val brand = MaterialTheme.colorScheme.primary
        val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
        val red = AirLevel.Unhealthy.color
        val top = max(points.maxOf { it.second }, limit).toFloat() * 1.05f
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val t0 = points.first().first
            val span = max(points.last().first - t0, 1L).toFloat()
            fun y(v: Int) = size.height - min(v.toFloat(), top) / top * size.height
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height))
            drawLine(red.copy(alpha = 0.6f), Offset(0f, y(limit)), Offset(size.width, y(limit)),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            val line = Path().apply {
                points.forEachIndexed { i, p ->
                    val x = (p.first - t0) / span * size.width
                    if (i == 0) moveTo(x, y(p.second)) else lineTo(x, y(p.second))
                }
            }
            drawPath(line, brand, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt.format(Instant.ofEpochSecond(points.first().first)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("dashed line = alert limit", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmt.format(Instant.ofEpochSecond(points.last().first)), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
