import CoreBluetooth
import Foundation

/// Talks to the Arduino through an HM-10 (Bluetooth LE) module.
/// An HC-05 will NOT work: it is Bluetooth Classic, which iOS apps can't open.
final class SensorManager: NSObject, ObservableObject {
    enum State: Equatable {
        case off, unauthorized, idle, scanning, connecting, connected, demo
    }

    struct Found: Identifiable, Equatable {
        let id: UUID
        let name: String
    }

    @Published private(set) var state: State = .idle
    @Published private(set) var found: [Found] = []
    @Published private(set) var value: Int?
    @Published private(set) var warmingUp = false
    @Published private(set) var deviceName: String?

    /// Called with every smoothed reading once the sensor is warm.
    var onReading: ((Int) -> Void)?

    var isLive: Bool { state == .connected || state == .demo }
    var hasSavedDevice: Bool { savedID != nil }

    private let service = CBUUID(string: "FFE0")
    private let characteristic = CBUUID(string: "FFE1")
    private let savedKey = "sensor.id"
    private let knownNames = ["airaware", "hmsoft", "hm-10", "bt05", "at-09", "jdy", "cc41"]

    private var central: CBCentralManager?
    private var peripheral: CBPeripheral?
    private var seen: [UUID: CBPeripheral] = [:]
    private var buffer = ""
    private var recent: [Int] = []
    private var wantsScan = false
    private var demoTimer: Timer?
    private var demoStep = 0.0

    private var savedID: UUID? {
        get { UserDefaults.standard.string(forKey: savedKey).flatMap(UUID.init) }
        set { UserDefaults.standard.set(newValue?.uuidString, forKey: savedKey) }
    }

    // MARK: Controls

    /// Reconnects to the sensor used last time. Doesn't ask for Bluetooth before it's needed.
    func resume() {
        if savedID != nil { startCentral() }
    }

    func scan() {
        stopDemo()
        found = []
        seen = [:]
        wantsScan = true
        if central == nil { startCentral() } else { beginScan() }
    }

    func stopScan() {
        wantsScan = false
        central?.stopScan()
        if state == .scanning { state = .idle }
    }

    func connect(_ item: Found) {
        guard let target = seen[item.id] else { return }
        stopScan()
        open(target)
    }

    /// Disconnects and stops reconnecting automatically.
    func forget() {
        savedID = nil
        if let p = peripheral { central?.cancelPeripheralConnection(p) }
        peripheral = nil
        deviceName = nil
        clearReading()
        state = .idle
    }

    func startDemo() {
        stopScan()
        if peripheral != nil { forget() }
        clearReading()
        demoStep = 0
        state = .demo
        deviceName = "Demo sensor"
        let timer = Timer(timeInterval: 1, repeats: true) { [weak self] _ in self?.demoTick() }
        demoTimer = timer
        RunLoop.main.add(timer, forMode: .common)
    }

    func stopDemo() {
        guard state == .demo else { return }
        demoTimer?.invalidate()
        demoTimer = nil
        deviceName = nil
        clearReading()
        state = .idle
    }

    // MARK: Internals

    private func startCentral() {
        if central == nil { central = CBCentralManager(delegate: self, queue: .main) }
    }

    private func beginScan() {
        guard central?.state == .poweredOn else { return }
        state = .scanning
        // Some HM-10 clones don't advertise FFE0, so scan for all and filter below.
        central?.scanForPeripherals(withServices: nil)
    }

    private func open(_ target: CBPeripheral) {
        peripheral = target
        target.delegate = self
        deviceName = target.name ?? "AirAware sensor"
        state = .connecting
        // A pending connect never times out, so the sensor reconnects when it is back in range.
        central?.connect(target)
    }

    private func clearReading() {
        value = nil
        warmingUp = false
        recent = []
        buffer = ""
    }

    private func demoTick() {
        demoStep += 1
        let wave = 330 + 170 * sin(demoStep / 9)
        accept(Int(wave) + Int.random(in: -8...8))
    }

    private func receive(_ data: Data) {
        // BLE delivers 20-byte pieces, so collect until a full line has arrived.
        buffer += String(decoding: data, as: UTF8.self)
        while let end = buffer.firstIndex(where: { $0.isNewline }) {
            let line = String(buffer[..<end])
            buffer = String(buffer[buffer.index(after: end)...])
            parse(line)
        }
        if buffer.count > 200 { buffer = "" }
    }

    /// Accepts "AQ:412", "WARM:60" (seconds left) or just "412".
    private func parse(_ raw: String) {
        let line = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if line.hasPrefix("WARM") {
            warmingUp = true
            return
        }
        let digits = line.hasPrefix("AQ:") ? String(line.dropFirst(3)) : line
        guard let number = Int(digits), (0...1023).contains(number) else { return }
        warmingUp = false
        accept(number)
    }

    private func accept(_ number: Int) {
        recent.append(number)
        if recent.count > 5 { recent.removeFirst() }
        let average = recent.reduce(0, +) / recent.count
        value = average
        // Wait for a few samples so one spike can't raise an alarm.
        if recent.count >= 3 { onReading?(average) }
    }
}

extension SensorManager: CBCentralManagerDelegate, CBPeripheralDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            if wantsScan {
                beginScan()
            } else if let id = savedID,
                      let known = central.retrievePeripherals(withIdentifiers: [id]).first {
                open(known)
            } else if state != .demo {
                state = .idle
            }
        case .unauthorized:
            if state != .demo { state = .unauthorized }
        case .poweredOff, .unsupported:
            if state != .demo { clearReading(); state = .off }
        default:
            break
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData: [String: Any], rssi RSSI: NSNumber) {
        let name = (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? p.name ?? ""
        let services = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? []
        let lower = name.lowercased()
        guard services.contains(service) || knownNames.contains(where: { lower.contains($0) }) else { return }
        guard seen[p.identifier] == nil else { return }
        seen[p.identifier] = p
        found.append(Found(id: p.identifier, name: name.isEmpty ? "Unnamed sensor" : name))
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        guard p == peripheral else { return }
        savedID = p.identifier
        clearReading()
        state = .connected
        p.discoverServices([service])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        if p == peripheral { state = .idle }
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        guard p == peripheral else { return }
        clearReading()
        state = .connecting
        central.connect(p)
    }

    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        p.services?.filter { $0.uuid == service }
            .forEach { p.discoverCharacteristics([characteristic], for: $0) }
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        s.characteristics?.filter { $0.uuid == characteristic }
            .forEach { p.setNotifyValue(true, for: $0) }
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        if let data = c.value { receive(data) }
    }
}
