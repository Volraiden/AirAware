import Foundation

/// The six official US AQI bands.
enum AirLevel: Int, CaseIterable, Identifiable, Comparable {
    case good, moderate, sensitive, unhealthy, veryUnhealthy, hazardous

    var id: Int { rawValue }
    static func < (a: AirLevel, b: AirLevel) -> Bool { a.rawValue < b.rawValue }

    init(aqi: Int) {
        switch aqi {
        case ...50: self = .good
        case ...100: self = .moderate
        case ...150: self = .sensitive
        case ...200: self = .unhealthy
        case ...300: self = .veryUnhealthy
        default: self = .hazardous
        }
    }

    var bounds: ClosedRange<Int> {
        switch self {
        case .good: return 0...50
        case .moderate: return 51...100
        case .sensitive: return 101...150
        case .unhealthy: return 151...200
        case .veryUnhealthy: return 201...300
        case .hazardous: return 301...500
        }
    }

    var rangeText: String {
        self == .hazardous ? "301+" : "\(bounds.lowerBound)–\(bounds.upperBound)"
    }

    var title: String {
        switch self {
        case .good: return "Good"
        case .moderate: return "Moderate"
        case .sensitive: return "Unhealthy for some"
        case .unhealthy: return "Unhealthy"
        case .veryUnhealthy: return "Very unhealthy"
        case .hazardous: return "Hazardous"
        }
    }

    /// Short enough to sit inside the gauge.
    var gaugeTitle: String {
        switch self {
        case .sensitive: return "Sensitive"
        case .veryUnhealthy: return "Very bad"
        default: return title
        }
    }

    var summary: String {
        switch self {
        case .good: return "The air is clean. Enjoy being outside."
        case .moderate: return "Fine for most people. Very sensitive people may notice it."
        case .sensitive: return "Children, older people and anyone with asthma or heart disease should take it easier."
        case .unhealthy: return "Everyone can start to feel it. Wear a proper mask outside."
        case .veryUnhealthy: return "Health alert. Keep trips outside short and masked."
        case .hazardous: return "Emergency conditions. Stay indoors if you can."
        }
    }

    var maskTitle: String {
        switch self {
        case .good, .moderate: return "No mask needed"
        case .sensitive: return "FFP2 / N95 if you are sensitive"
        case .unhealthy: return "Wear an FFP2 or N95 outside"
        case .veryUnhealthy: return "FFP2 or N95 every time you go out"
        case .hazardous: return "FFP2, N95 or better. Avoid going out"
        }
    }

    var needsMask: Bool { self >= .unhealthy }

    var actions: [AdviceItem] {
        switch self {
        case .good:
            return [.init("figure.run", "Great time for sport and walks"),
                    .init("window.vertical.open", "Open the windows and air out your room")]
        case .moderate:
            return [.init("figure.walk", "Normal activity is fine"),
                    .init("lungs", "Very sensitive to pollution? Take more breaks outside")]
        case .sensitive:
            return [.init("figure.run", "Shorten long or intense training outdoors"),
                    .init("lungs", "Asthma: keep your quick-relief inhaler with you"),
                    .init("window.vertical.closed", "Close windows facing busy roads")]
        case .unhealthy:
            return [.init("figure.run", "Move sport indoors or to another day"),
                    .init("window.vertical.closed", "Keep windows closed"),
                    .init("air.purifier", "Run an air purifier if you have one"),
                    .init("heart", "Children, older people, asthma or heart disease: avoid effort outside")]
        case .veryUnhealthy:
            return [.init("house", "Stay inside as much as you can"),
                    .init("figure.run", "No sport outdoors"),
                    .init("window.vertical.closed", "Keep windows shut and run a purifier"),
                    .init("flame", "Don't smoke, burn candles or fry food indoors"),
                    .init("cross.case", "Chest pain or trouble breathing? Get medical help")]
        case .hazardous:
            return [.init("house", "Everyone: avoid all physical activity outside"),
                    .init("bed.double", "Sensitive groups: stay in and keep activity low"),
                    .init("window.vertical.closed", "Seal gaps, keep windows shut, run a purifier"),
                    .init("flame", "Don't smoke, burn candles or fry food indoors"),
                    .init("cross.case", "Chest pain or trouble breathing? Get medical help now")]
        }
    }
}

struct AdviceItem: Identifiable {
    let icon: String
    let text: String
    var id: String { text }
    init(_ icon: String, _ text: String) { self.icon = icon; self.text = text }
}

/// What the raw MQ-135 number means. It is a relative gas reading (0–1023), NOT an AQI.
enum SensorLevel {
    case clean, rising, bad

    init(value: Int, limit: Int) {
        if value > limit { self = .bad }
        else if Double(value) > Double(limit) * 0.75 { self = .rising }
        else { self = .clean }
    }

    var title: String {
        switch self {
        case .clean: return "Clean"
        case .rising: return "Rising"
        case .bad: return "Polluted"
        }
    }
}

/// Decides when an alert may fire: once on crossing the limit, then quiet until
/// the air recovers, with a minimum gap so the phone never spams.
struct AlertGate {
    var minimumGap: TimeInterval
    private(set) var armed = true
    private(set) var lastFired: Date?

    init(minimumGap: TimeInterval) { self.minimumGap = minimumGap }

    mutating func shouldFire(value: Int, limit: Int, recovery: Int, now: Date = Date()) -> Bool {
        if value <= recovery { armed = true }
        guard value > limit, armed else { return false }
        if let last = lastFired, now.timeIntervalSince(last) < minimumGap { return false }
        armed = false
        lastFired = now
        return true
    }
}
