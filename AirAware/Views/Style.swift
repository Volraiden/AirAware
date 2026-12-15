import SwiftUI

extension Color {
    static let brand = Color(red: 0.18, green: 0.52, blue: 0.27)
    static let page = Color(uiColor: .systemGroupedBackground)
    static let card = Color(uiColor: .secondarySystemGroupedBackground)
}

extension AirLevel {
    var color: Color {
        switch self {
        case .good: return Color(red: 0.22, green: 0.58, blue: 0.31)
        case .moderate: return Color(red: 0.89, green: 0.68, blue: 0.08)
        case .sensitive: return Color(red: 0.93, green: 0.49, blue: 0.13)
        case .unhealthy: return Color(red: 0.84, green: 0.20, blue: 0.18)
        case .veryUnhealthy: return Color(red: 0.55, green: 0.27, blue: 0.62)
        case .hazardous: return Color(red: 0.56, green: 0.10, blue: 0.20)
        }
    }
    /// Text that stays readable on top of `color`.
    var onColor: Color { self == .moderate || self == .sensitive ? .black : .white }
}

extension SensorLevel {
    var color: Color {
        switch self {
        case .clean: return AirLevel.good.color
        case .rising: return AirLevel.moderate.color
        case .bad: return AirLevel.unhealthy.color
        }
    }
}

struct Card: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

extension View {
    func card() -> some View { modifier(Card()) }
}

func display(_ value: Double?) -> String {
    value.map { String(Int($0.rounded())) } ?? "–"
}
