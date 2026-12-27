import Foundation
import Observation
import WristlineKit

struct SeenApp: Codable, Identifiable, Equatable {
    let id: String
    var name: String
}

/// Everything the screens show, and the actions they can take.
@MainActor @Observable
final class WatchModel {
    private(set) var link: LinkState = .idle
    private(set) var isPaired = false
    private(set) var found: [FoundWatch] = []
    private(set) var info: WatchInfo?
    private(set) var status: WatchStatus?
    private(set) var ancsAllowed = true
    private(set) var ledger = HealthLedger()
    private(set) var apps: [SeenApp] = []
    private(set) var watchIsCallingPhone = false
    private(set) var healthError: String?
    let isDemo: Bool

    var prefs = Prefs() {
        didSet {
            guard prefs != oldValue else { return }
            save(prefs, "prefs")
            watch.send(.prefs(prefs))
        }
    }
    var writesToAppleHealth = false {
        didSet {
            guard writesToAppleHealth != oldValue else { return }
            save(writesToAppleHealth, "appleHealth")
        }
    }

    @ObservationIgnored private let watch = WatchLink()
    @ObservationIgnored private let health = AppleHealth()
    @ObservationIgnored private let alerter = PhoneAlerter()
    @ObservationIgnored private let folder: URL?

    var isConnected: Bool { link == .connected }

    /// `-demo` shows sample data, for the simulator (which has no Bluetooth) and screenshots.
    static func make() -> WatchModel {
        ProcessInfo.processInfo.arguments.contains("-demo") ? demo() : WatchModel(isDemo: false)
    }

    private init(isDemo: Bool) {
        self.isDemo = isDemo
        folder = isDemo ? nil : try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        guard !isDemo else { return }
        prefs = load("prefs") ?? Prefs()
        ledger = load("ledger") ?? HealthLedger()
        apps = load("apps") ?? []
        info = load("info")
        writesToAppleHealth = load("appleHealth") ?? false
        watch.delegate = self
        isPaired = watch.isPaired
        if isPaired { watch.start() } // otherwise Bluetooth access is asked for when pairing starts
    }

    // MARK: Actions

    func scan() {
        found = []
        watch.scan()
    }

    func stopScan() { watch.stopScan() }

    func connect(_ w: FoundWatch) { watch.connect(w.id) }

    func retry() { watch.retry() }

    func forget() {
        watch.forget()
        isPaired = false
        info = nil
        status = nil
        remove("info")
    }

    func ringWatch(_ on: Bool) {
        watch.send(.find(on: on))
        if on { Task { await alerter.askPermission() } } // so the watch can ring the iPhone too
    }

    func stopRingingPhone() {
        watchIsCallingPhone = false
        alerter.stop()
    }

    func refresh() { watch.send(.statusGet) }

    func setAppleHealth(_ on: Bool) async {
        healthError = nil
        guard on else { writesToAppleHealth = false; return }
        do {
            try await health.requestAccess()
            writesToAppleHealth = true
        } catch {
            healthError = "Apple Health isn't available: \(error.localizedDescription)"
        }
    }

    // MARK: Health

    private func received(_ samples: [Sample], lastID: Int) {
        guard let watchID = info?.id else { return }
        ledger.add(samples, from: watchID)
        guard save(ledger, "ledger") else { return } // not confirmed, so the watch keeps its copy
        Task {
            if writesToAppleHealth {
                do {
                    try await health.save(samples, watchID: watchID, name: info?.displayName ?? "Watch")
                    healthError = nil
                } catch AppleHealth.Problem.notAllowed {
                    healthError = "Apple Health isn't accepting data. Check Wristline in the Health app."
                } catch {
                    healthError = "Couldn't save to Apple Health. Wristline will try again."
                    return
                }
            }
            watch.send(.healthAck(upTo: lastID))
        }
    }

    // MARK: Storage

    @discardableResult
    private func save(_ value: some Encodable, _ name: String) -> Bool {
        guard let folder else { return false }
        do {
            // Readable after the first unlock, because syncing also runs while the phone is locked.
            try JSONEncoder().encode(value).write(to: folder.appendingPathComponent("\(name).json"),
                                                  options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return true
        } catch {
            return false
        }
    }

    private func load<T: Decodable>(_ name: String) -> T? {
        guard let folder, let data = try? Data(contentsOf: folder.appendingPathComponent("\(name).json")) else { return nil }
        return try? JSONDecoder().decode(T.self, from: data)
    }

    private func remove(_ name: String) {
        if let folder { try? FileManager.default.removeItem(at: folder.appendingPathComponent("\(name).json")) }
    }
}

extension WatchModel: WatchLinkDelegate {
    func linkChanged(_ state: LinkState) {
        link = state
        if state == .connected {
            isPaired = true
            let now = Date()
            watch.send(.hello(time: Int(now.timeIntervalSince1970), tz: TimeZone.current.secondsFromGMT(for: now)))
            watch.send(.prefs(prefs))
        } else if watchIsCallingPhone {
            stopRingingPhone()
        }
    }

    func linkFound(_ w: FoundWatch) {
        if let i = found.firstIndex(where: { $0.id == w.id }) {
            if !w.model.isEmpty { found[i] = w } // the model arrives in a second packet
        } else {
            found.append(w)
        }
    }

    func linkANCSAllowed(_ allowed: Bool) { ancsAllowed = allowed }

    func linkReceived(_ message: FromWatch) {
        switch message {
        case let .hello(i):
            info = i
            save(i, "info")
        case let .status(s): status = s
        case let .findPhone(on):
            watchIsCallingPhone = on
            on ? alerter.start() : alerter.stop()
        case let .appSeen(id, name):
            apps.removeAll { $0.id == id }
            apps.append(SeenApp(id: id, name: name))
            apps.sort { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
            save(apps, "apps")
        case let .health(samples, lastID): received(samples, lastID: lastID)
        }
    }
}

private extension WatchModel {
    static func demo() -> WatchModel {
        let m = WatchModel(isDemo: true)
        let env = ProcessInfo.processInfo.environment
        m.isPaired = env["WRISTLINE_TAB"] != "pairing"
        guard m.isPaired else { return m }
        let now = Int(Date().timeIntervalSince1970)
        m.link = .connected
        m.info = WatchInfo(id: "demo", model: "SM-R960", os: "16", app: "1.0")
        m.status = WatchStatus(battery: 72, charging: false, freeMB: 7400, totalMB: 11200, ancs: true, ams: true,
                               finding: false, time: now, tz: TimeZone.current.secondsFromGMT(), missing: [])
        m.apps = [("com.demo.cal", "Calendar"), ("com.demo.mail", "Mail"), ("com.demo.msg", "Messages"), ("com.demo.news", "News")].map(SeenApp.init)
        m.prefs.blocked = ["com.demo.news"]
        var id = 0
        var samples: [Sample] = []
        let midnight = Int(Calendar.current.startOfDay(for: .now).timeIntervalSince1970)
        for day in 0..<7 {
            for hour in 0..<24 {
                let t = midnight - day * 86400 + hour * 3600
                guard t <= now else { continue }
                let awake = (7...22).contains(hour)
                id += 1
                if awake { samples.append(Sample(id: id, kind: .steps, start: t, end: t + 600, value: Double(220 + (hour * 97 + day * 211) % 640))) }
                id += 1
                samples.append(Sample(id: id, kind: .hr, start: t, end: t, value: Double((awake ? 68 : 54) + (hour * 13 + day * 5) % 17)))
            }
        }
        m.ledger.add(samples, from: "demo")
        return m
    }
}
