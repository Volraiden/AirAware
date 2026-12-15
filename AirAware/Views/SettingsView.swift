import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var sensor: SensorManager
    @State private var alertsBlocked = false

    private var limit: Binding<Double> {
        Binding(get: { Double(model.sensorLimit) }, set: { model.sensorLimit = Int(($0 / 10).rounded()) * 10 })
    }

    var body: some View {
        NavigationStack {
            Form {
                sensorSection

                Section {
                    VStack(alignment: .leading) {
                        LabeledContent("Alert above", value: "\(model.sensorLimit)")
                        Slider(value: limit, in: 100...900) { Text("Sensor alert limit") }
                    }
                    Toggle("Sensor alerts", isOn: $model.sensorAlerts)
                    Toggle("City alerts (AQI above 150)", isOn: $model.cityAlerts)
                    Button("Send a test alert") {
                        Task { alertsBlocked = !(await model.sendTestAlert()) }
                    }
                } header: {
                    Text("Alerts")
                } footer: {
                    Text("The sensor number runs from 0 to 1023 and is not an AQI. Note its value in clean air and set the limit well above it. The device's red light always uses 400.")
                }

                Section("Location") {
                    Toggle("Use my location", isOn: $model.useLocation)
                    if !model.useLocation {
                        Picker("City", selection: $model.cityName) {
                            ForEach(City.all) { Text($0.name).tag($0.name) }
                        }
                    }
                }

                Section("Data") {
                    Link("Air quality: Open-Meteo", destination: URL(string: "https://open-meteo.com")!)
                    Link("Model: Copernicus CAMS", destination: URL(string: "https://atmosphere.copernicus.eu")!)
                    Link("Advice: AirNow", destination: URL(string: "https://www.airnow.gov")!)
                }
            }
            .navigationTitle("Settings")
            .onChange(of: model.useLocation) { _, _ in Task { await model.refresh() } }
            .onChange(of: model.cityName) { _, _ in Task { await model.refresh() } }
            .onDisappear { sensor.stopScan() }
            .alert("Alerts are turned off", isPresented: $alertsBlocked) {
                Button("OK", role: .cancel) { }
            } message: {
                Text("Allow notifications for AirAware in iPhone Settings.")
            }
        }
    }

    private var sensorSection: some View {
        Section {
            switch sensor.state {
            case .off:
                Text("Bluetooth is off")
            case .unauthorized:
                Text("Allow Bluetooth for AirAware in iPhone Settings")
            case .idle:
                Button("Find my sensor") { sensor.scan() }
            case .scanning:
                HStack {
                    Text("Searching…")
                    Spacer()
                    ProgressView()
                }
                ForEach(sensor.found) { item in
                    Button { sensor.connect(item) } label: {
                        Label(item.name, systemImage: "dot.radiowaves.left.and.right")
                    }
                }
                Button("Stop", role: .cancel) { sensor.stopScan() }
            case .connecting, .connected:
                LabeledContent(sensor.deviceName ?? "Sensor",
                               value: sensor.state == .connected ? "Connected" : "Connecting…")
                Button("Forget this sensor", role: .destructive) { sensor.forget() }
            case .demo:
                LabeledContent("Demo sensor", value: sensor.value.map(String.init) ?? "–")
            }

            Toggle("Demo sensor", isOn: Binding(
                get: { sensor.state == .demo },
                set: { $0 ? sensor.startDemo() : sensor.stopDemo() }))
        } header: {
            Text("Sensor")
        } footer: {
            Text("Needs a Bluetooth LE module such as the HM-10. Demo plays made-up readings so you can show the app without the device.")
        }
    }
}

