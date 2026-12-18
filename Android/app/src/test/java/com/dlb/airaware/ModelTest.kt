package com.dlb.airaware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test fun aqiBandsMatchUsEpa() {
        assertEquals(AirLevel.Good, AirLevel.of(50))
        assertEquals(AirLevel.Moderate, AirLevel.of(51))
        assertEquals(AirLevel.Unhealthy, AirLevel.of(151))
        assertEquals(AirLevel.Hazardous, AirLevel.of(301))
        assertEquals(AirLevel.Hazardous, AirLevel.of(999))
        assertFalse(AirLevel.Sensitive.needsMask)
        assertTrue(AirLevel.Unhealthy.needsMask)
    }

    @Test fun sensorLevelUsesTheLimit() {
        assertEquals(SensorLevel.Clean, SensorLevel.of(300, 400))
        assertEquals(SensorLevel.Rising, SensorLevel.of(301, 400))
        assertEquals(SensorLevel.Rising, SensorLevel.of(400, 400))
        assertEquals(SensorLevel.Bad, SensorLevel.of(401, 400))
    }

    @Test fun alertFiresOnceThenWaitsForRecovery() {
        val gate = AlertGate(minimumGapMs = 1000)
        assertFalse(gate.shouldFire(400, 400, 370, now = 0))     // at the limit is not above it
        assertTrue(gate.shouldFire(450, 400, 370, now = 0))
        assertFalse(gate.shouldFire(460, 400, 370, now = 5000))  // still high: quiet
        assertFalse(gate.shouldFire(380, 400, 370, now = 6000))  // dipped, but not recovered
        assertFalse(gate.shouldFire(450, 400, 370, now = 7000))
        assertFalse(gate.shouldFire(360, 400, 370, now = 8000))  // recovered, re-armed
        assertTrue(gate.shouldFire(450, 400, 370, now = 9000))
    }

    @Test fun alertRespectsMinimumGap() {
        val gate = AlertGate(minimumGapMs = 10_000)
        assertTrue(gate.shouldFire(450, 400, 370, now = 0))
        gate.shouldFire(300, 400, 370, now = 1000)               // recovers
        assertFalse(gate.shouldFire(450, 400, 370, now = 2000))  // too soon
        assertTrue(gate.shouldFire(450, 400, 370, now = 11_000))
    }

    @Test fun parsesSensorLines() {
        assertEquals(SensorLine.Reading(412), parseSensorLine("AQ:412"))
        assertEquals(SensorLine.Reading(412), parseSensorLine(" aq:412 \r"))
        assertEquals(SensorLine.Reading(7), parseSensorLine("7"))
        assertEquals(SensorLine.Reading(893), parseSensorLine("Raw: 893 | V: 4.36 V | BAD AIR"))
        assertEquals(SensorLine.Warming, parseSensorLine("WARM:60"))
        assertNull(parseSensorLine("AQ:1024"))
        assertNull(parseSensorLine("AQ:-1"))
        assertNull(parseSensorLine("garbage"))
        assertNull(parseSensorLine(""))
    }

    @Test fun lineBufferJoinsBluetoothFragments() {
        val buffer = LineBuffer()
        assertEquals(emptyList<String>(), buffer.feed("AQ:4"))
        assertEquals(listOf("AQ:412"), buffer.feed("12\nAQ"))
        assertEquals(listOf("AQ:5", "WARM:3"), buffer.feed(":5\r\nWARM:3\n"))
        assertEquals(emptyList<String>(), buffer.feed("x".repeat(300)))  // junk without a newline is dropped
        assertEquals(listOf("AQ:9"), buffer.feed("AQ:9\n"))
    }

    @Test fun smootherWaitsForThreeSamples() {
        val s = Smoother()
        s.add(1000); assertFalse(s.ready)
        s.add(100); assertFalse(s.ready)
        assertEquals(400, s.add(100)); assertTrue(s.ready)
        repeat(5) { s.add(100) }
        assertEquals(100, s.add(100))                            // the old spike has dropped out
    }

    @Test fun parsesOpenMeteoResponse() {
        val now = 1_700_000_000L
        val air = """{"current":{"us_aqi":163.4,"pm2_5":61.2,"pm10":80.0,"nitrogen_dioxide":37.6},
            "hourly":{"time":[${now - 90_000},${now - 3600},${now - 60},${now + 3600}],
            "pm2_5":[1.0,40.0,null,99.0],"carbon_dioxide":[400.0,415.0,420.0,430.0]}}"""
        val weather = """{"current":{"temperature_2m":22.4,"relative_humidity_2m":45}}"""
        val s = AirQualityService.parseSnapshot(air, weather, now * 1000)
        assertEquals(163, s.aqi)
        assertEquals(AirLevel.Unhealthy, s.level)
        assertEquals(1, s.trend.size)                            // too old, null and future points are skipped
        assertEquals(40.0, s.trend[0].pm25, 0.0)
        assertEquals(420.0, s.co2ppm!!, 0.0)                     // latest past value
        assertEquals(20.0, s.no2ppb!!, 0.01)
        assertEquals(22.4, s.temperature!!, 0.0)
        assertEquals(45.0, s.humidity!!, 0.0)
    }

    @Test fun snapshotSurvivesMissingWeather() {
        val air = """{"current":{"us_aqi":20,"pm2_5":null,"pm10":null,"nitrogen_dioxide":null}}"""
        val s = AirQualityService.parseSnapshot(air, null, 0)
        assertEquals(20, s.aqi)
        assertNull(s.pm25); assertNull(s.temperature); assertTrue(s.trend.isEmpty())
    }

    @Test(expected = AirException::class) fun missingAqiIsAnError() {
        AirQualityService.parseSnapshot("""{"current":{"us_aqi":null}}""", null, 0)
    }

    @Test fun parsesCityList() {
        val json = """[{"current":{"us_aqi":42.0,"pm2_5":10.0}},{"current":{"us_aqi":null,"pm2_5":null}},{"current":{"us_aqi":180.6,"pm2_5":70.0}}]"""
        val r = AirQualityService.parseReadings(json, City.all.take(3))
        assertEquals(listOf("Tashkent", "Bukhara"), r.map { it.city.name })
        assertEquals(181, r[1].aqi)
    }

    @Test
    fun calibrationShiftsCleanAirToNominal() {
        assertEquals(300, calibrated(300, null))
        assertEquals(CLEAN_AIR, calibrated(220, 220))
        assertEquals(CLEAN_AIR + 180, calibrated(400, 220))
        assertEquals(0, calibrated(10, 220))
        assertEquals(1023, calibrated(1023, 0))
    }

    @Test
    fun historyKeepsOnePerMinuteAnd24Hours() {
        val h = SensorHistory()
        assertTrue(h.add(0, 100))
        assertFalse(h.add(30, 101))
        assertTrue(h.add(60, 102))
        assertTrue(h.add(24 * 3600 + 30, 103))
        assertEquals(listOf(60L to 102, 24 * 3600L + 30 to 103), h.points)
        assertEquals(h.points, SensorHistory(h.encode()).points)
        assertEquals(emptyList<Pair<Long, Int>>(), SensorHistory("junk\n1,x").points)
    }
}
