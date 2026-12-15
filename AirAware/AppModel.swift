import CoreLocation
import SwiftUI

enum AppTab: Hashable { case home, advice, map, settings }

@MainActor
final class AppModel: ObservableObject {
    static let defaultSensorLimit = 400
    /// City AQI above this is "Unhealthy" for everyone.
    static let cityLimit = 150

    @Published var tab: AppTab = .home
    @Published private(set) var air: AirSnapshot?
    @Published private(set) var place = "Finding you…"
    @Published private(set) var loading = false
    @Published private(set) var errorText: String?
    @Published private(set) var cities: [CityReading] = []
    @Published private(set) var citiesFailed = false

    @AppStorage("sensor.limit") var sensorLimit = AppModel.defaultSensorLimit
    @AppStorage("alerts.sensor") var sensorAlerts = true
    @AppStorage("alerts.city") var cityAlerts = true
    @AppStorage("place.useLocation") var useLocation = true
    @AppStorage("place.city") var cityName = City.tashkent.name

    let sensor = SensorManager()
    private let service = AirQualityService()
    private let location = LocationManager()
    private let notifier = Notifier()
    private var sensorGate = AlertGate(minimumGap: 10 * 60)
    private var cityGate = AlertGate(minimumGap: 6 * 3600)
    private var lastAttempt = Date.distantPast
    private var started = false

    func start() async {
        guard !started else { return }
        started = true
        notifier.onOpen = { [weak self] in
            Task { @MainActor in self?.tab = .advice }
        }
        sensor.onReading = { [weak self] value in
            Task { @MainActor in self?.handleSensor(value) }
        }
        sensor.resume()
        await refresh()
        _ = await notifier.requestPermission()
        checkCityAlert()
    }

    func refresh() async {
        guard !loading else { return }
        loading = true
        lastAttempt = Date()
        defer { loading = false }

        let city = City.all.first { $0.name == cityName } ?? .tashkent
        var spot = CLLocation(latitude: city.latitude, longitude: city.longitude)
        var name = city.name
        if useLocation, let here = await location.current() {
            spot = here
            name = await location.placeName(for: here) ?? "Your location"
        }
        place = name

        do {
            air = try await service.snapshot(latitude: spot.coordinate.latitude,
                                             longitude: spot.coordinate.longitude)
            errorText = nil
            if started { checkCityAlert() }
        } catch {
            errorText = (error as? AirError)?.errorDescription
                ?? "Can't reach the air quality service. Check your internet and pull down to retry."
        }
    }

    func refreshIfStale() async {
        guard started, Date().timeIntervalSince(lastAttempt) > 15 * 60 else { return }
        await refresh()
    }

    func loadCities() async {
        do {
            cities = try await service.readings(for: City.all)
            citiesFailed = false
        } catch {
            citiesFailed = true
        }
    }

    func sendTestAlert() async -> Bool {
        guard await notifier.requestPermission() else { return false }
        notifier.send(id: "test", title: "AirAware test alert",
                      body: "Alerts work. A real one tells you to put on a mask and what to do.")
        return true
    }

    private func handleSensor(_ value: Int) {
        let limit = sensorLimit
        if sensorAlerts, sensorGate.shouldFire(value: value, limit: limit, recovery: limit - 30) {
            let demo = sensor.state == .demo ? "Demo: " : ""
            notifier.send(id: "sensor", title: "\(demo)Bad air around you",
                          body: "Sensor reads \(value), above \(limit). Put on an FFP2/N95 mask and move to fresh air.")
        }
        // Sensor data keeps the app awake in the background, so use it to keep city data fresh too.
        Task { await refreshIfStale() }
    }

    private func checkCityAlert() {
        guard cityAlerts, let air else { return }
        if cityGate.shouldFire(value: air.aqi, limit: Self.cityLimit, recovery: Self.cityLimit) {
            notifier.send(id: "city", title: "\(air.level.title) air in \(place)",
                          body: "AQI \(air.aqi). \(air.level.maskTitle).")
        }
    }
}
