import CoreLocation

/// One-shot location. Returns nil when the user says no, so the app can fall back to a city.
final class LocationManager: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var waiting: [CheckedContinuation<CLLocation?, Never>] = []

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyKilometer
    }

    @MainActor
    func current() async -> CLLocation? {
        await withCheckedContinuation { continuation in
            waiting.append(continuation)
            switch manager.authorizationStatus {
            case .notDetermined: manager.requestWhenInUseAuthorization()
            case .authorizedWhenInUse, .authorizedAlways: manager.requestLocation()
            default: finish(nil)
            }
        }
    }

    func placeName(for location: CLLocation) async -> String? {
        let place = try? await CLGeocoder().reverseGeocodeLocation(location).first
        return place?.locality ?? place?.administrativeArea ?? place?.name
    }

    private func finish(_ location: CLLocation?) {
        let list = waiting
        waiting = []
        list.forEach { $0.resume(returning: location) }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard !waiting.isEmpty else { return }
        switch manager.authorizationStatus {
        case .notDetermined: break
        case .authorizedWhenInUse, .authorizedAlways: manager.requestLocation()
        default: finish(nil)
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        finish(locations.last)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        finish(nil)
    }
}
