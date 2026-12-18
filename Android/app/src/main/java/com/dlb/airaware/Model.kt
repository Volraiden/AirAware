package com.dlb.airaware

class AdviceItem(val icon: String, val text: String)

/** The six official US AQI bands. */
enum class AirLevel(
    val low: Int,
    val high: Int,
    val title: String,
    val gaugeTitle: String,
    val summary: String,
    val maskTitle: String,
    val actions: List<AdviceItem>,
) {
    Good(0, 50, "Good", "Good",
        "The air is clean. Enjoy being outside.",
        "No mask needed",
        listOf(AdviceItem("🏃", "Great time for sport and walks"),
            AdviceItem("🪟", "Open the windows and air out your room"))),
    Moderate(51, 100, "Moderate", "Moderate",
        "Fine for most people. Very sensitive people may notice it.",
        "No mask needed",
        listOf(AdviceItem("🚶", "Normal activity is fine"),
            AdviceItem("🫁", "Very sensitive to pollution? Take more breaks outside"))),
    Sensitive(101, 150, "Unhealthy for some", "Sensitive",
        "Children, older people and anyone with asthma or heart disease should take it easier.",
        "FFP2 / N95 if you are sensitive",
        listOf(AdviceItem("🏃", "Shorten long or intense training outdoors"),
            AdviceItem("🫁", "Asthma: keep your quick-relief inhaler with you"),
            AdviceItem("🪟", "Close windows facing busy roads"))),
    Unhealthy(151, 200, "Unhealthy", "Unhealthy",
        "Everyone can start to feel it. Wear a proper mask outside.",
        "Wear an FFP2 or N95 outside",
        listOf(AdviceItem("🏃", "Move sport indoors or to another day"),
            AdviceItem("🪟", "Keep windows closed"),
            AdviceItem("🌀", "Run an air purifier if you have one"),
            AdviceItem("❤️", "Children, older people, asthma or heart disease: avoid effort outside"))),
    VeryUnhealthy(201, 300, "Very unhealthy", "Very bad",
        "Health alert. Keep trips outside short and masked.",
        "FFP2 or N95 every time you go out",
        listOf(AdviceItem("🏠", "Stay inside as much as you can"),
            AdviceItem("🏃", "No sport outdoors"),
            AdviceItem("🪟", "Keep windows shut and run a purifier"),
            AdviceItem("🔥", "Don't smoke, burn candles or fry food indoors"),
            AdviceItem("🚑", "Chest pain or trouble breathing? Get medical help"))),
    Hazardous(301, 500, "Hazardous", "Hazardous",
        "Emergency conditions. Stay indoors if you can.",
        "FFP2, N95 or better. Avoid going out",
        listOf(AdviceItem("🏠", "Everyone: avoid all physical activity outside"),
            AdviceItem("🛏️", "Sensitive groups: stay in and keep activity low"),
            AdviceItem("🪟", "Seal gaps, keep windows shut, run a purifier"),
            AdviceItem("🔥", "Don't smoke, burn candles or fry food indoors"),
            AdviceItem("🚑", "Chest pain or trouble breathing? Get medical help now")));

    val rangeText get() = if (this == Hazardous) "301+" else "$low–$high"
    val needsMask get() = this >= Unhealthy

    companion object {
        fun of(aqi: Int) = entries.firstOrNull { aqi <= it.high } ?: Hazardous
    }
}

/** What the raw MQ-135 number means. It is a relative gas reading (0–1023), NOT an AQI. */
enum class SensorLevel(val title: String) {
    Clean("Clean"), Rising("Rising"), Bad("Polluted");

    companion object {
        fun of(value: Int, limit: Int) = when {
            value > limit -> Bad
            value > limit * 0.75 -> Rising
            else -> Clean
        }
    }
}

/**
 * Decides when an alert may fire: once on crossing the limit, then quiet until
 * the air recovers, with a minimum gap so the phone never spams.
 */
class AlertGate(private val minimumGapMs: Long) {
    private var armed = true
    private var lastFired: Long? = null

    @Synchronized
    fun shouldFire(value: Int, limit: Int, recovery: Int, now: Long = System.currentTimeMillis()): Boolean {
        if (value <= recovery) armed = true
        if (value <= limit || !armed) return false
        lastFired?.let { if (now - it < minimumGapMs) return false }
        armed = false
        lastFired = now
        return true
    }
}

sealed interface SensorLine {
    data object Warming : SensorLine
    data class Reading(val value: Int) : SensorLine
}

/** Accepts "AQ:412", "WARM:60" (seconds left) or just "412". Anything else is ignored. */
fun parseSensorLine(raw: String): SensorLine? {
    val line = raw.trim().uppercase()
    if (line.startsWith("WARM")) return SensorLine.Warming
    // Also accepts the team's fseproject4.ino format: "Raw: 893 | V: 4.36 V | BAD AIR"
    val number = (if (line.startsWith("RAW:")) line.removePrefix("RAW:").substringBefore('|') else line.removePrefix("AQ:"))
        .trim().toIntOrNull() ?: return null
    return if (number in 0..1023) SensorLine.Reading(number) else null
}

/** Bluetooth delivers small pieces, so collect text until whole lines have arrived. */
class LineBuffer {
    private val buffer = StringBuilder()

    fun feed(text: String): List<String> {
        buffer.append(text)
        val lines = ArrayList<String>()
        while (true) {
            val end = buffer.indexOfFirst { it == '\n' || it == '\r' }
            if (end < 0) break
            if (end > 0) lines += buffer.substring(0, end)  // \r\n would otherwise yield an empty line
            buffer.delete(0, end + 1)
        }
        if (buffer.length > 200) buffer.clear()
        return lines
    }

    fun clear() = buffer.clear()
}

/** Average of the last five readings; [ready] once three have arrived so one spike can't raise an alarm. */
class Smoother {
    private val recent = ArrayDeque<Int>()

    fun add(value: Int): Int {
        recent.addLast(value)
        if (recent.size > 5) recent.removeFirst()
        return recent.sum() / recent.size
    }

    val ready get() = recent.size >= 3
    val average get() = if (recent.isEmpty()) 0 else recent.sum() / recent.size
    fun clear() = recent.clear()
}

class City(val name: String, val latitude: Double, val longitude: Double) {
    companion object {
        val tashkent = City("Tashkent", 41.3111, 69.2797)
        val all = listOf(
            tashkent,
            City("Samarkand", 39.6547, 66.9758),
            City("Bukhara", 39.7747, 64.4286),
            City("Andijan", 40.7821, 72.3442),
            City("Namangan", 40.9983, 71.6726),
            City("Fergana", 40.3864, 71.7864),
            City("Jizzakh", 40.1158, 67.8422),
            City("Gulistan", 40.4897, 68.7842),
            City("Navoiy", 40.0844, 65.3792),
            City("Qarshi", 38.8606, 65.7891),
            City("Termez", 37.2242, 67.2783),
            City("Urgench", 41.5500, 60.6333),
            City("Nukus", 42.4531, 59.6103),
        )
    }
}

class TrendPoint(val epochSeconds: Long, val pm25: Double)

class AirSnapshot(
    val aqi: Int,
    val pm25: Double?,
    val pm10: Double?,
    val no2ppb: Double?,
    val co2ppm: Double?,
    val temperature: Double?,
    val humidity: Double?,
    val trend: List<TrendPoint>,
    val fetchedAtMs: Long,
) {
    val level get() = AirLevel.of(aqi)
}

class CityReading(val city: City, val aqi: Int, val pm25: Double?) {
    val level get() = AirLevel.of(aqi)
}

fun display(value: Double?) = value?.let { Math.round(it).toString() } ?: "–"

/** What a healthy MQ-135 reads in clean air, roughly. Calibration shifts readings so clean air lands here. */
const val CLEAN_AIR = 150

/** Shifts a raw reading so the baseline measured in clean air maps to [CLEAN_AIR]. No baseline: unchanged. */
fun calibrated(raw: Int, baseline: Int?): Int =
    if (baseline == null) raw else (raw - baseline + CLEAN_AIR).coerceIn(0, 1023)

/** Sensor readings of the last 24 h, at most one per minute, as "epochSeconds,value" lines. */
class SensorHistory(text: String = "") {
    private val samples = ArrayDeque<Pair<Long, Int>>()
    val points: List<Pair<Long, Int>> get() = samples.toList()

    init {
        for (line in text.lines()) {
            val (t, v) = line.split(",").takeIf { it.size == 2 } ?: continue
            samples += (t.toLongOrNull() ?: continue) to (v.toIntOrNull() ?: continue)
        }
    }

    /** Returns true when the sample was kept. */
    fun add(nowSeconds: Long, value: Int): Boolean {
        if (samples.isNotEmpty() && nowSeconds - samples.last().first < 60) return false
        samples += nowSeconds to value
        while (samples.isNotEmpty() && nowSeconds - samples.first().first > 24 * 3600) samples.removeFirst()
        return true
    }

    fun encode() = samples.joinToString("\n") { "${it.first},${it.second}" }
}
