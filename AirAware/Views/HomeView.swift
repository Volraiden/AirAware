import Charts
import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    Label(model.place, systemImage: "mappin.circle.fill")
                        .font(.subheadline.weight(.medium))
                        .symbolRenderingMode(.hierarchical)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    if let error = model.errorText {
                        Label(error, systemImage: "wifi.exclamationmark")
                            .font(.subheadline)
                            .card()
                    }

                    AQIGauge(aqi: model.air?.aqi)
                        .frame(width: 210, height: 210)
                        .padding(.vertical, 8)

                    if let level = model.air?.level {
                        Button { model.tab = .advice } label: {
                            HStack(spacing: 12) {
                                Image(systemName: level.needsMask ? "facemask.fill" : "checkmark.circle.fill")
                                    .font(.title3)
                                    .foregroundStyle(level.color)
                                Text(level.summary)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                                Image(systemName: "chevron.right")
                                    .font(.footnote.weight(.semibold))
                                    .foregroundStyle(.tertiary)
                            }
                            .card()
                        }
                        .buttonStyle(.plain)
                    }

                    SensorCard()
                    MetricsGrid(air: model.air)
                    TrendCard(points: model.air?.trend ?? [])

                    if let date = model.air?.fetchedAt {
                        Text("City data updated \(date.formatted(date: .omitted, time: .shortened)) · Open-Meteo / CAMS")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .padding(.top, 4)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
            .background(Color.page)
            .navigationTitle("AirAware")
            .navigationBarTitleDisplayMode(.inline)
            .refreshable { await model.refresh() }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    if model.loading {
                        ProgressView()
                    } else {
                        Button { Task { await model.refresh() } } label: {
                            Image(systemName: "arrow.clockwise")
                        }
                        .accessibilityLabel("Refresh")
                    }
                }
            }
        }
    }
}

struct AQIGauge: View {
    let aqi: Int?
    private let sweep = 0.78

    /// Every band gets an equal share of the ring, so low values stay visible.
    private var fraction: Double {
        guard let aqi else { return 0 }
        let level = AirLevel(aqi: aqi)
        let low = Double(level.bounds.lowerBound), high = Double(level.bounds.upperBound)
        let inside = min(max((Double(aqi) - low) / (high - low), 0), 1)
        return (Double(level.rawValue) + inside) / Double(AirLevel.allCases.count)
    }

    var body: some View {
        let level = aqi.map(AirLevel.init(aqi:))
        ZStack {
            Circle()
                .trim(from: 0, to: sweep)
                .stroke(Color.primary.opacity(0.09), style: StrokeStyle(lineWidth: 16, lineCap: .round))
                .rotationEffect(.degrees(90 + (1 - sweep) * 180))
            Circle()
                .trim(from: 0, to: sweep * max(fraction, aqi == nil ? 0 : 0.02))
                .stroke(level?.color ?? .clear, style: StrokeStyle(lineWidth: 16, lineCap: .round))
                .rotationEffect(.degrees(90 + (1 - sweep) * 180))
                .animation(.easeOut(duration: 0.8), value: fraction)
            VStack(spacing: 4) {
                Text(level?.gaugeTitle ?? "Loading")
                    .font(.title2.weight(.bold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text(aqi.map { "AQI \($0)" } ?? "AQI –")
                    .font(.body)
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 30)
        }
        .padding(8)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(aqi.map { "Air quality index \($0), \(AirLevel(aqi: $0).title)" } ?? "Loading air quality")
    }
}

struct SensorCard: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var sensor: SensorManager

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label(sensor.state == .demo ? "Your sensor (demo)" : "Your sensor",
                      systemImage: "sensor.fill")
                    .font(.subheadline.weight(.semibold))
                Spacer()
                if let value = sensor.value {
                    let level = SensorLevel(value: value, limit: model.sensorLimit)
                    HStack(spacing: 6) {
                        Circle().fill(level.color).frame(width: 9, height: 9)
                        Text(level.title).font(.subheadline)
                    }
                }
            }

            if let value = sensor.value {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text("\(value)")
                        .font(.system(.largeTitle, weight: .bold))
                        .monospacedDigit()
                        .contentTransition(.numericText())
                    Text("alert above \(model.sensorLimit)")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                SensorBar(value: value, limit: model.sensorLimit)
                if value > model.sensorLimit {
                    Text("Bad air around you. Put on a mask and move to fresh air.")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(AirLevel.unhealthy.color)
                }
            } else {
                Text(statusText)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                if sensor.state == .idle {
                    Button("Connect sensor") { model.tab = .settings }
                        .buttonStyle(.borderedProminent)
                        .buttonBorderShape(.capsule)
                }
            }
        }
        .card()
    }

    private var statusText: String {
        switch sensor.state {
        case .off: return "Bluetooth is off. Turn it on to use your sensor."
        case .unauthorized: return "AirAware isn't allowed to use Bluetooth. Change this in iPhone Settings."
        case .idle: return "Measure the air right where you are with the AirAware device."
        case .scanning: return "Looking for your sensor…"
        case .connecting: return "Waiting for your sensor. Check it is switched on and nearby."
        case .connected where sensor.warmingUp: return "Connected. The sensor is warming up…"
        case .connected, .demo: return "Connected. Waiting for the first reading…"
        }
    }
}

struct SensorBar: View {
    let value: Int
    let limit: Int

    var body: some View {
        GeometryReader { geo in
            let width = geo.size.width
            ZStack(alignment: .leading) {
                Capsule().fill(Color.primary.opacity(0.09))
                Capsule()
                    .fill(SensorLevel(value: value, limit: limit).color)
                    .frame(width: max(8, width * CGFloat(value) / 1023))
                Rectangle()
                    .fill(Color.primary.opacity(0.55))
                    .frame(width: 2, height: 16)
                    .offset(x: width * CGFloat(limit) / 1023)
            }
            .animation(.easeOut(duration: 0.4), value: value)
        }
        .frame(height: 8)
        .padding(.vertical, 4)
        .accessibilityHidden(true)
    }
}

struct MetricsGrid: View {
    let air: AirSnapshot?

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
            tile("PM2.5", display(air?.pm25), "µg/m³")
            tile("PM10", display(air?.pm10), "µg/m³")
            tile("CO₂", display(air?.co2ppm), "ppm")
            tile("NO₂", display(air?.no2ppb), "ppb")
            tile("Temp", display(air?.temperature), "°C")
            tile("Humidity", display(air?.humidity), "%")
        }
    }

    private func tile(_ name: String, _ value: String, _ unit: String) -> some View {
        VStack(spacing: 3) {
            Text(name).font(.footnote.weight(.medium)).foregroundStyle(.secondary)
            Text(value).font(.title3.weight(.bold)).monospacedDigit()
            Text(unit).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(Color.card, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(name) \(value) \(unit)")
    }
}

struct TrendCard: View {
    let points: [TrendPoint]

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("PM2.5, last 24 hours").font(.subheadline.weight(.semibold))
            if points.isEmpty {
                Text("No trend yet")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, minHeight: 120)
            } else {
                Chart(points) { point in
                    AreaMark(x: .value("Time", point.date), y: .value("PM2.5", point.pm25))
                        .foregroundStyle(LinearGradient(colors: [Color.brand.opacity(0.25), Color.brand.opacity(0.02)],
                                                        startPoint: .top, endPoint: .bottom))
                        .interpolationMethod(.monotone)
                    LineMark(x: .value("Time", point.date), y: .value("PM2.5", point.pm25))
                        .foregroundStyle(Color.brand)
                        .lineStyle(StrokeStyle(lineWidth: 2))
                        .interpolationMethod(.monotone)
                }
                .chartXAxis {
                    AxisMarks(values: .stride(by: .hour, count: 6)) { _ in
                        AxisGridLine()
                        AxisValueLabel(format: .dateTime.hour())
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: .automatic(desiredCount: 3))
                }
                .frame(height: 140)
            }
        }
        .card()
    }
}
