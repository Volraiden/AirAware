import Foundation

struct TrendPoint: Identifiable {
    let date: Date
    let pm25: Double
    var id: Date { date }
}

struct AirSnapshot {
    var aqi: Int
    var pm25: Double?
    var pm10: Double?
    var no2ppb: Double?
    var co2ppm: Double?
    var temperature: Double?
    var humidity: Double?
    var trend: [TrendPoint]
    var fetchedAt: Date
    var level: AirLevel { AirLevel(aqi: aqi) }
}

struct CityReading: Identifiable {
    let city: City
    let aqi: Int
    let pm25: Double?
    var id: String { city.id }
    var level: AirLevel { AirLevel(aqi: aqi) }
}

enum AirError: LocalizedError {
    case badResponse, noData
    var errorDescription: String? {
        switch self {
        case .badResponse: return "The air quality service didn't answer. Pull down to try again."
        case .noData: return "No air quality data for this place right now."
        }
    }
}

/// Open-Meteo: free for non-commercial use, no API key. https://open-meteo.com
struct AirQualityService {
    private struct AirResponse: Decodable {
        struct Current: Decodable {
            let us_aqi: Double?
            let pm2_5: Double?
            let pm10: Double?
            let nitrogen_dioxide: Double?
        }
        struct Hourly: Decodable {
            let time: [Int]
            let pm2_5: [Double?]?
            let carbon_dioxide: [Double?]?
        }
        let current: Current
        let hourly: Hourly?
    }

    private struct WeatherResponse: Decodable {
        struct Current: Decodable {
            let temperature_2m: Double?
            let relative_humidity_2m: Double?
        }
        let current: Current
    }

    func snapshot(latitude: Double, longitude: Double) async throws -> AirSnapshot {
        // Two decimals (about 1 km) is plenty, and keeps the exact position private.
        let place = [URLQueryItem(name: "latitude", value: Self.coordinate(latitude)),
                     URLQueryItem(name: "longitude", value: Self.coordinate(longitude)),
                     URLQueryItem(name: "timezone", value: "auto"),
                     URLQueryItem(name: "timeformat", value: "unixtime")]

        async let weather: WeatherResponse? = try? get(
            "https://api.open-meteo.com/v1/forecast",
            place + [URLQueryItem(name: "current", value: "temperature_2m,relative_humidity_2m")])

        let air: AirResponse = try await get(
            "https://air-quality-api.open-meteo.com/v1/air-quality",
            place + [URLQueryItem(name: "current", value: "us_aqi,pm2_5,pm10,nitrogen_dioxide"),
                     URLQueryItem(name: "hourly", value: "pm2_5,carbon_dioxide"),
                     URLQueryItem(name: "past_days", value: "1"),
                     URLQueryItem(name: "forecast_days", value: "1")])

        guard let aqi = air.current.us_aqi else { throw AirError.noData }
        let now = Date()
        var trend: [TrendPoint] = []
        var co2: Double?

        if let hourly = air.hourly {
            for (i, stamp) in hourly.time.enumerated() {
                let date = Date(timeIntervalSince1970: TimeInterval(stamp))
                guard date <= now, date >= now.addingTimeInterval(-24 * 3600) else { continue }
                if let list = hourly.pm2_5, i < list.count, let v = list[i] {
                    trend.append(TrendPoint(date: date, pm25: v))
                }
                if let list = hourly.carbon_dioxide, i < list.count, let v = list[i] { co2 = v }
            }
        }

        let conditions = await weather
        return AirSnapshot(
            aqi: Int(aqi.rounded()),
            pm25: air.current.pm2_5,
            pm10: air.current.pm10,
            // µg/m³ to ppb for NO₂ at 25 °C
            no2ppb: air.current.nitrogen_dioxide.map { $0 / 1.88 },
            co2ppm: co2,
            temperature: conditions?.current.temperature_2m,
            humidity: conditions?.current.relative_humidity_2m,
            trend: trend,
            fetchedAt: now)
    }

    /// One request for every city on the map.
    func readings(for cities: [City]) async throws -> [CityReading] {
        let list: [AirResponse] = try await get(
            "https://air-quality-api.open-meteo.com/v1/air-quality",
            [URLQueryItem(name: "latitude", value: cities.map { Self.coordinate($0.latitude) }.joined(separator: ",")),
             URLQueryItem(name: "longitude", value: cities.map { Self.coordinate($0.longitude) }.joined(separator: ",")),
             URLQueryItem(name: "current", value: "us_aqi,pm2_5,pm10,nitrogen_dioxide")])
        return zip(cities, list).compactMap { city, r in
            r.current.us_aqi.map { CityReading(city: city, aqi: Int($0.rounded()), pm25: r.current.pm2_5) }
        }
    }

    private static func coordinate(_ value: Double) -> String {
        String(format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), value)
    }

    private func get<T: Decodable>(_ base: String, _ query: [URLQueryItem]) async throws -> T {
        var parts = URLComponents(string: base)!
        parts.queryItems = query
        var request = URLRequest(url: parts.url!)
        request.timeoutInterval = 15
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw AirError.badResponse }
        return try JSONDecoder().decode(T.self, from: data)
    }
}
