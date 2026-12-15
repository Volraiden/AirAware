import SwiftUI

struct AdviceView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var sensor: SensorManager

    private var sensorHigh: Bool { (sensor.value ?? 0) > model.sensorLimit }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if sensorHigh { sensorWarning }

                    if let air = model.air {
                        header(air)
                        masks(air.level)
                        actions(air.level)
                    } else {
                        Text(model.errorText ?? "Loading advice for your location…")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .card()
                    }

                    Text("All levels")
                        .font(.headline)
                        .padding(.top, 12)
                    VStack(spacing: 0) {
                        ForEach(AirLevel.allCases) { level in
                            LevelRow(level: level, isCurrent: level == model.air?.level)
                            if level != .hazardous { Divider().padding(.leading, 16) }
                        }
                    }
                    .background(Color.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    Text("Based on US EPA AirNow guidance. General information, not medical advice.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .padding(.top, 4)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
            }
            .background(Color.page)
            .navigationTitle("Advice")
        }
    }

    private var sensorWarning: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(sensor.state == .demo ? "Demo: your sensor is above \(model.sensorLimit)"
                                        : "Your sensor is above \(model.sensorLimit)",
                  systemImage: "exclamationmark.triangle.fill")
                .font(.headline)
            Text("It is detecting smoke, fumes or gases right where you are.")
            VStack(alignment: .leading, spacing: 6) {
                Text("1. Move away from the source.")
                Text("2. Indoors: open windows, if the air outside is cleaner.")
                Text("3. Smoke or dust: put on an FFP2 or N95.")
                Text("4. Smell gas? Don't touch switches. Leave, then call emergency services.")
            }
            Text("FFP2 and N95 masks stop particles, not gases.").font(.footnote)
        }
        .font(.subheadline)
        .foregroundStyle(.white)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AirLevel.unhealthy.color, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func header(_ air: AirSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("\(model.place) · AQI \(air.aqi)").font(.subheadline.weight(.medium))
            Text(air.level.title).font(.title.weight(.bold))
            Text(air.level.summary).font(.subheadline)
        }
        .foregroundStyle(air.level.onColor)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(air.level.color, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private func masks(_ level: AirLevel) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Mask for outdoor city air").font(.headline)
            Text(level.maskTitle).font(.subheadline.weight(.medium))
            if level >= .sensitive {
                maskRow("checkmark.circle.fill", .brand, "FFP2, N95 or KN95", "Filters fine dust. Must seal around nose and cheeks.")
                maskRow("minus.circle.fill", .orange, "Surgical mask", "Leaks at the sides. Only a little protection.")
                maskRow("xmark.circle.fill", .red, "Cloth mask or scarf", "Doesn't stop PM2.5.")
            }
        }
        .card()
    }

    private func maskRow(_ icon: String, _ color: Color, _ title: String, _ detail: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon).foregroundStyle(color).font(.title3)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.subheadline.weight(.medium))
                Text(detail).font(.footnote).foregroundStyle(.secondary)
            }
        }
    }

    private func actions(_ level: AirLevel) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("What to do").font(.headline)
            ActionList(level: level)
        }
        .card()
    }
}

struct ActionList: View {
    let level: AirLevel

    var body: some View {
        ForEach(level.actions) { item in
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: item.icon)
                    .foregroundStyle(Color.brand)
                    .frame(width: 26)
                Text(item.text)
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
        }
    }
}

struct LevelRow: View {
    let level: AirLevel
    let isCurrent: Bool
    @State private var open = false

    var body: some View {
        DisclosureGroup(isExpanded: $open) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: "facemask").foregroundStyle(Color.brand).frame(width: 26)
                    Text(level.maskTitle).font(.subheadline.weight(.medium))
                    Spacer(minLength: 0)
                }
                ActionList(level: level)
            }
            .padding(.top, 10)
        } label: {
            HStack(spacing: 10) {
                Circle().fill(level.color).frame(width: 12, height: 12)
                Text(level.title)
                    .font(.subheadline.weight(isCurrent ? .bold : .regular))
                    .foregroundStyle(Color.primary)
                if isCurrent {
                    Text("Now").font(.caption.weight(.semibold)).foregroundStyle(Color.secondary)
                }
                Spacer()
                Text(level.rangeText)
                    .font(.subheadline)
                    .monospacedDigit()
                    .foregroundStyle(Color.secondary)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }
}
