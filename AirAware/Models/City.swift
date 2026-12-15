import CoreLocation

struct City: Identifiable, Hashable {
    let name: String
    let latitude: Double
    let longitude: Double
    var id: String { name }
    var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }

    static let tashkent = City(name: "Tashkent", latitude: 41.3111, longitude: 69.2797)

    static let all: [City] = [
        tashkent,
        City(name: "Samarkand", latitude: 39.6547, longitude: 66.9758),
        City(name: "Bukhara", latitude: 39.7747, longitude: 64.4286),
        City(name: "Andijan", latitude: 40.7821, longitude: 72.3442),
        City(name: "Namangan", latitude: 40.9983, longitude: 71.6726),
        City(name: "Fergana", latitude: 40.3864, longitude: 71.7864),
        City(name: "Jizzakh", latitude: 40.1158, longitude: 67.8422),
        City(name: "Gulistan", latitude: 40.4897, longitude: 68.7842),
        City(name: "Navoiy", latitude: 40.0844, longitude: 65.3792),
        City(name: "Qarshi", latitude: 38.8606, longitude: 65.7891),
        City(name: "Termez", latitude: 37.2242, longitude: 67.2783),
        City(name: "Urgench", latitude: 41.5500, longitude: 60.6333),
        City(name: "Nukus", latitude: 42.4531, longitude: 59.6103)
    ]
}
