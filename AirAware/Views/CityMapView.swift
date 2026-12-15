import MapKit
import SwiftUI

struct CityMapView: View {
    @EnvironmentObject private var model: AppModel
    @State private var selected: String?
    @State private var camera: MapCameraPosition = .region(MKCoordinateRegion(
        center: CLLocationCoordinate2D(latitude: 40.6, longitude: 66.2),
        span: MKCoordinateSpan(latitudeDelta: 11, longitudeDelta: 15)))

    private var reading: CityReading? { model.cities.first { $0.id == selected } }

    var body: some View {
        NavigationStack {
            Map(position: $camera) {
                UserAnnotation()
                ForEach(model.cities) { item in
                    Annotation(item.city.name, coordinate: item.city.coordinate) {
                        Button { selected = item.id } label: {
                            Text("\(item.aqi)")
                                .font(.footnote.weight(.bold))
                                .monospacedDigit()
                                .foregroundStyle(item.level.onColor)
                                .frame(minWidth: 34, minHeight: 34)
                                .background(item.level.color, in: Circle())
                                .overlay(Circle().stroke(.white, lineWidth: selected == item.id ? 3 : 1.5))
                                .scaleEffect(selected == item.id ? 1.2 : 1)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("\(item.city.name), AQI \(item.aqi), \(item.level.title)")
                    }
                }
            }
            .mapStyle(.standard(pointsOfInterest: .excludingAll))
            .safeAreaInset(edge: .bottom) { panel }
            .navigationTitle("Air quality map")
            .navigationBarTitleDisplayMode(.inline)
            .task { await model.loadCities() }
        }
    }

    @ViewBuilder private var panel: some View {
        Group {
            if let reading {
                HStack(alignment: .center, spacing: 12) {
                    Circle().fill(reading.level.color).frame(width: 14, height: 14)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(reading.city.name).font(.headline)
                        Text("\(reading.level.title) · AQI \(reading.aqi) · PM2.5 \(display(reading.pm25)) µg/m³")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                }
            } else if model.citiesFailed && model.cities.isEmpty {
                HStack {
                    Text("Couldn't load the cities.").font(.subheadline)
                    Spacer()
                    Button("Try again") { Task { await model.loadCities() } }
                }
            } else {
                Text(model.cities.isEmpty ? "Loading cities…" : "Tap a city to see its air quality.")
                    .font(.subheadline)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .padding(16)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .padding(.horizontal, 16)
        .padding(.bottom, 12)
    }
}
