package com.dlb.airaware

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

enum class AppTab { Home, Advice, Map, Settings }

class AppModel(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("airaware", Context.MODE_PRIVATE)
    private val notifier = Notifier(app)

    val sensor = SensorManager(app, scope)

    val tab = MutableStateFlow(AppTab.Home)
    private val _air = MutableStateFlow<AirSnapshot?>(null)
    private val _place = MutableStateFlow("Finding you…")
    private val _loading = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _cities = MutableStateFlow<List<CityReading>>(emptyList())
    private val _citiesFailed = MutableStateFlow(false)
    val air: StateFlow<AirSnapshot?> = _air
    val place: StateFlow<String> = _place
    val loading: StateFlow<Boolean> = _loading
    val errorText: StateFlow<String?> = _error
    val cities: StateFlow<List<CityReading>> = _cities
    val citiesFailed: StateFlow<Boolean> = _citiesFailed

    // Settings survive restarts.
    val sensorLimit = setting("sensor.limit", DEFAULT_SENSOR_LIMIT)
    val sensorAlerts = setting("alerts.sensor", true)
    val cityAlerts = setting("alerts.city", true)
    val useLocation = setting("place.useLocation", true)
    val cityName = setting("place.city", City.tashkent.name)

    private val historyFile = java.io.File(app.filesDir, "sensor-history.csv")
    private val history = SensorHistory(runCatching { historyFile.readText() }.getOrDefault(""))
    private val _history = MutableStateFlow(history.points)
    /** Sensor readings of the last 24 h as (epochSeconds, value). */
    val sensorHistory: StateFlow<List<Pair<Long, Int>>> = _history

    private var alerted = false
    private val sensorGate = AlertGate(10 * 60_000L)
    private val cityGate = AlertGate(6 * 3600_000L)
    private var lastAttempt = 0L
    private var started = false

    fun start() {
        if (started) return
        started = true
        sensor.onReading = { value -> scope.launch { handleSensor(value) } }
        scope.launch {
            sensor.state.collect { s ->
                // Keep the app alive in the background only while a real sensor is connected.
                if (s == SensorManager.State.Connected || s == SensorManager.State.Connecting) SensorService.start(app)
                else SensorService.stop(app)
            }
        }
        sensor.resume()
        scope.launch { refresh() }
    }

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        lastAttempt = System.currentTimeMillis()
        scope.launch {
            try {
                val city = City.all.firstOrNull { it.name == cityName.value } ?: City.tashkent
                var latitude = city.latitude
                var longitude = city.longitude
                var name = city.name
                if (useLocation.value) {
                    currentLocation()?.let {
                        latitude = it.latitude
                        longitude = it.longitude
                        name = placeName(it) ?: "Your location"
                    }
                }
                _place.value = name
                try {
                    _air.value = AirQualityService.snapshot(latitude, longitude)
                    _error.value = null
                    if (started) checkCityAlert()
                } catch (e: AirException) {
                    _error.value = e.message
                } catch (e: Exception) {
                    _error.value = "Can't reach the air quality service. Check your internet and pull down to retry."
                }
            } finally {
                _loading.value = false
            }
        }
    }

    fun refreshIfStale() {
        if (started && System.currentTimeMillis() - lastAttempt > 15 * 60_000L) refresh()
    }

    fun loadCities() {
        scope.launch {
            try {
                _cities.value = AirQualityService.readings(City.all)
                _citiesFailed.value = false
            } catch (e: Exception) {
                _citiesFailed.value = true
            }
        }
    }

    /** Returns false when notifications are blocked, so the UI can explain. */
    fun sendTestAlert(): Boolean {
        if (!notifier.enabled) return false
        notifier.send("test", "AirAware test alert",
            "Alerts work. A real one tells you to put on a mask and what to do.")
        return true
    }

    private fun handleSensor(value: Int) {
        val limit = sensorLimit.value
        if (sensorAlerts.value && sensorGate.shouldFire(value, limit, recovery = limit - 30)) {
            val demo = if (sensor.state.value == SensorManager.State.Demo) "Demo: " else ""
            notifier.send("sensor", "${demo}Bad air around you",
                "Sensor reads $value, above $limit. Put on an FFP2/N95 mask and move to fresh air.")
            alerted = true
        } else if (alerted && value < limit - 30) {
            alerted = false
            if (sensorAlerts.value) notifier.send("sensor-clear", "Air is clean again",
                "Sensor reads $value. You can take the mask off.")
        }
        if (sensor.state.value != SensorManager.State.Demo && history.add(System.currentTimeMillis() / 1000, value)) {
            _history.value = history.points
            scope.launch(Dispatchers.IO) { runCatching { historyFile.writeText(history.encode()) } }
        }
        // Sensor data keeps the app awake in the background, so use it to keep city data fresh too.
        refreshIfStale()
    }

    private fun checkCityAlert() {
        val air = _air.value ?: return
        if (cityAlerts.value && cityGate.shouldFire(air.aqi, CITY_LIMIT, recovery = CITY_LIMIT)) {
            notifier.send("city", "${air.level.title} air in ${_place.value}",
                "AQI ${air.aqi}. ${air.level.maskTitle}.")
        }
    }

    // region Location

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * One-shot location. Gives up after a few seconds (indoors a GPS fix can take minutes) and uses
     * the last known spot instead. Returns null when denied or unavailable, so the app falls back to a city.
     */
    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        if (!hasLocationPermission()) return null
        val manager = app.getSystemService(LocationManager::class.java)
        fun lastKnown() = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstNotNullOfOrNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            ?: return lastKnown()
        val fresh = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, ContextCompat.getMainExecutor(app)) {
                    cont.resume(it)
                }
            }
        }
        return fresh ?: lastKnown()
    }

    @Suppress("DEPRECATION")
    private suspend fun placeName(location: Location): String? = withContext(Dispatchers.IO) {
        runCatching {
            Geocoder(app).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
                ?.let { it.locality ?: it.adminArea ?: it.featureName }
        }.getOrNull()
    }

    // endregion

    private fun <T : Any> setting(key: String, default: T): Setting<T> = Setting(prefs, key, default)

    companion object {
        const val DEFAULT_SENSOR_LIMIT = 400

        /** City AQI above this is "Unhealthy" for everyone. */
        const val CITY_LIMIT = 150
    }
}

/** A value kept in SharedPreferences that the UI can observe. */
class Setting<T : Any>(
    private val prefs: android.content.SharedPreferences,
    private val key: String,
    default: T,
) {
    private val flow = MutableStateFlow(read(default))
    val state: StateFlow<T> get() = flow
    var value: T
        get() = flow.value
        set(v) {
            flow.value = v
            prefs.edit().apply {
                when (v) {
                    is Int -> putInt(key, v)
                    is Boolean -> putBoolean(key, v)
                    is String -> putString(key, v)
                }
            }.apply()
        }

    @Suppress("UNCHECKED_CAST")
    private fun read(default: T): T = when (default) {
        is Int -> prefs.getInt(key, default)
        is Boolean -> prefs.getBoolean(key, default)
        is String -> prefs.getString(key, default)
        else -> default
    } as T
}
