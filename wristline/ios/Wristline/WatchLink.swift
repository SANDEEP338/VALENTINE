import CoreBluetooth
import Foundation
import WristlineKit

/// The Bluetooth side: finds the watch, keeps the connection, moves messages.
@MainActor
protocol WatchLinkDelegate: AnyObject {
    func linkChanged(_ state: LinkState)
    func linkFound(_ watch: FoundWatch)
    func linkReceived(_ message: FromWatch)
    func linkANCSAllowed(_ allowed: Bool)
}

enum LinkState: Equatable {
    case bluetoothOff, bluetoothDenied, idle, scanning, connecting, connected
    case failed(String)
}

struct FoundWatch: Identifiable, Equatable {
    let id: UUID
    let model: String
}

/// All CoreBluetooth callbacks arrive on the main queue, which the manager is created with.
final class WatchLink: NSObject {
    private static let service = CBUUID(string: "8F1D0001-6C2B-4E57-9A3E-2B7C5D1E4A60")
    private static let toWatch = CBUUID(string: "8F1D0002-6C2B-4E57-9A3E-2B7C5D1E4A60")
    private static let fromWatch = CBUUID(string: "8F1D0003-6C2B-4E57-9A3E-2B7C5D1E4A60")
    private static let savedKey = "watchPeripheral"

    weak var delegate: (any WatchLinkDelegate)?
    private var central: CBCentralManager?
    private var peripheral: CBPeripheral?
    private var found: [UUID: CBPeripheral] = [:]
    private var writable: CBCharacteristic?
    private var assembler = Framing.Assembler()
    private var outbox: [Data] = []
    private var writing = false
    private var wantsScan = false

    var isPaired: Bool { UserDefaults.standard.string(forKey: Self.savedKey) != nil }

    /// Creating the manager is what makes iOS ask for Bluetooth access.
    func start() {
        guard central == nil else { return }
        central = CBCentralManager(delegate: self, queue: .main, options: [CBCentralManagerOptionRestoreIdentifierKey: "wristline"])
    }

    func scan() {
        wantsScan = true
        start()
        guard central?.state == .poweredOn else { return }
        found = [:]
        central?.scanForPeripherals(withServices: [Self.service])
        report(.scanning)
    }

    func stopScan() {
        wantsScan = false
        if central?.state == .poweredOn { central?.stopScan() }
    }

    func connect(_ id: UUID) {
        guard let p = found[id] else { return }
        stopScan()
        connect(p)
    }

    /// Tries the saved watch again after a failure.
    func retry() {
        if central?.state == .poweredOn { reconnectSaved() }
    }

    func forget() {
        UserDefaults.standard.removeObject(forKey: Self.savedKey)
        let old = peripheral
        dropped()
        peripheral = nil
        if let old, central?.state == .poweredOn { central?.cancelPeripheralConnection(old) }
        report(.idle)
    }

    func send(_ message: ToWatch) {
        guard let peripheral, writable != nil else { return }
        // The without-response size is one packet; larger values become slow "long writes".
        outbox += Framing.split(message.encoded(), maxFrame: peripheral.maximumWriteValueLength(for: .withoutResponse))
        pump()
    }

    private func pump() {
        guard !writing, let peripheral, let writable, !outbox.isEmpty else { return }
        writing = true
        peripheral.writeValue(outbox.removeFirst(), for: writable, type: .withResponse)
    }

    private func connect(_ p: CBPeripheral) {
        peripheral = p
        p.delegate = self
        report(.connecting)
        // Never times out: iOS reconnects by itself whenever the watch is back in range.
        // RequiresANCS makes iOS ask to share notifications with the watch.
        central?.connect(p, options: [CBConnectPeripheralOptionRequiresANCS: true])
    }

    private func reconnectSaved() {
        if let p = peripheral, p.state == .connected {
            p.discoverServices([Self.service])
        } else if let p = peripheral {
            connect(p)
        } else if let id = UserDefaults.standard.string(forKey: Self.savedKey).flatMap(UUID.init),
                  let p = central?.retrievePeripherals(withIdentifiers: [id]).first {
            connect(p)
        }
    }

    private func dropped() {
        writable = nil
        outbox = []
        writing = false
        assembler.reset()
    }

    private func report(_ state: LinkState) {
        MainActor.assumeIsolated { delegate?.linkChanged(state) }
    }
}

extension WatchLink: CBCentralManagerDelegate {
    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        // iOS relaunched the app in the background for this watch.
        guard let p = (dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first else { return }
        peripheral = p
        p.delegate = self
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            if wantsScan { scan() } else if isPaired { reconnectSaved() } else { report(.idle) }
        case .unauthorized:
            dropped()
            report(.bluetoothDenied)
        case .poweredOff, .unsupported:
            dropped()
            report(.bluetoothOff)
        default: break
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber) {
        found[p.identifier] = p
        let data = (advertisementData[CBAdvertisementDataServiceDataKey] as? [CBUUID: Data])?[Self.service]
        let model = data.map { String(decoding: $0, as: UTF8.self) } ?? ""
        MainActor.assumeIsolated { delegate?.linkFound(FoundWatch(id: p.identifier, model: model)) }
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        MainActor.assumeIsolated { delegate?.linkANCSAllowed(p.ancsAuthorized) }
        p.discoverServices([Self.service])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        guard p.identifier == peripheral?.identifier else { return }
        let removed = (error as? CBError)?.code == .peerRemovedPairingInformation
        report(.failed(removed
            ? "The watch no longer knows this iPhone. In Settings > Bluetooth, forget the watch, then pair again."
            : "The watch didn't answer. Keep it close and try again."))
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        guard p.identifier == peripheral?.identifier else { return }
        dropped()
        if isPaired {
            connect(p)
        } else {
            peripheral = nil
            report(.failed("Pairing didn't finish. Accept the pairing request on both the iPhone and the watch."))
        }
    }

    func centralManager(_ central: CBCentralManager, didUpdateANCSAuthorizationFor p: CBPeripheral) {
        MainActor.assumeIsolated { delegate?.linkANCSAllowed(p.ancsAuthorized) }
    }
}

extension WatchLink: CBPeripheralDelegate {
    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let s = p.services?.first(where: { $0.uuid == Self.service }) else { return }
        p.discoverCharacteristics([Self.toWatch, Self.fromWatch], for: s)
    }

    func peripheral(_ p: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        // The watch app restarted.
        guard invalidatedServices.contains(where: { $0.uuid == Self.service }) else { return }
        dropped()
        report(.connecting)
        p.discoverServices([Self.service])
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        writable = service.characteristics?.first { $0.uuid == Self.toWatch }
        // The characteristic is encrypted, so the first subscription shows the pairing prompt.
        guard let c = service.characteristics?.first(where: { $0.uuid == Self.fromWatch }) else { return }
        if c.isNotifying {
            report(.connected) // iOS kept the connection while the app was closed
        } else {
            p.setNotifyValue(true, for: c)
        }
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor c: CBCharacteristic, error: Error?) {
        if error != nil || !c.isNotifying {
            if isPaired {
                report(.failed("The watch refused the connection. In Settings > Bluetooth, forget the watch, then forget it here and pair again."))
            } else {
                central?.cancelPeripheralConnection(p)
            }
            return
        }
        UserDefaults.standard.set(p.identifier.uuidString, forKey: Self.savedKey)
        report(.connected)
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        guard error == nil, let value = c.value, let message = assembler.add(value), let parsed = FromWatch.parse(message) else { return }
        MainActor.assumeIsolated { delegate?.linkReceived(parsed) }
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor c: CBCharacteristic, error: Error?) {
        writing = false
        if error != nil { outbox = [] } // the rest of that message is useless now
        pump()
    }
}
