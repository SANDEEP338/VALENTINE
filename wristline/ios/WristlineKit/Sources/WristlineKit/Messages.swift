import Foundation

/// What the watch should show and record. Kept on the iPhone and sent on every connection.
public struct Prefs: Codable, Equatable, Sendable {
    public var notify = true
    public var calls = true
    public var health = true
    public var blocked: Set<String> = []

    public init() {}
}

public enum ToWatch: Equatable, Sendable {
    case hello(time: Int, tz: Int)
    case prefs(Prefs)
    case statusGet
    case find(on: Bool)
    case healthAck(upTo: Int)

    public func encoded() -> Data {
        var o: [String: Any]
        switch self {
        case let .hello(time, tz): o = ["t": "hello", "v": 1, "time": time, "tz": tz]
        case let .prefs(p):
            o = ["t": "prefs", "notify": p.notify, "calls": p.calls, "health": p.health, "blocked": p.blocked.sorted()]
        case .statusGet: o = ["t": "status.get"]
        case let .find(on): o = ["t": "find", "on": on]
        case let .healthAck(id): o = ["t": "health.ack", "upTo": id]
        }
        // Only strings, numbers and booleans, so this cannot fail.
        return try! JSONSerialization.data(withJSONObject: o, options: [.sortedKeys])
    }
}

public struct WatchInfo: Codable, Equatable, Sendable {
    public var id: String
    public var model: String
    public var os: String
    public var app: String

    public init(id: String, model: String, os: String, app: String) {
        (self.id, self.model, self.os, self.app) = (id, model, os, app)
    }

    /// The name people know, from Samsung's model number.
    public var displayName: String {
        switch model.prefix(7) {
        case "SM-R950", "SM-R955", "SM-R960", "SM-R965": "Galaxy Watch6 Classic"
        case "SM-R930", "SM-R935", "SM-R940", "SM-R945": "Galaxy Watch6"
        default: model.isEmpty ? "Watch" : model
        }
    }
}

public struct WatchStatus: Codable, Equatable, Sendable {
    public var battery: Int
    public var charging: Bool
    public var freeMB: Int
    public var totalMB: Int
    public var ancs: Bool
    public var ams: Bool
    public var finding: Bool
    public var time: Int
    public var tz: Int
    public var missing: [String]

    public init(battery: Int, charging: Bool, freeMB: Int, totalMB: Int, ancs: Bool, ams: Bool,
                finding: Bool, time: Int, tz: Int, missing: [String]) {
        (self.battery, self.charging, self.freeMB, self.totalMB) = (battery, charging, freeMB, totalMB)
        (self.ancs, self.ams, self.finding, self.time, self.tz, self.missing) = (ancs, ams, finding, time, tz, missing)
    }

    /// Without an Android phone the watch may keep the wrong time zone or drift.
    public func clockProblem(now: Int, phoneTZ: Int) -> String? {
        if tz != phoneTZ { return "The watch is set to a different time zone." }
        let minutes = abs(time - now) / 60
        return minutes >= 2 ? "The watch's clock is off by \(minutes) minutes." : nil
    }
}

public struct Sample: Equatable, Sendable {
    public enum Kind: String, Sendable { case steps, distance, hr }
    public var id: Int
    public var kind: Kind
    public var start: Int
    public var end: Int
    public var value: Double

    public init(id: Int, kind: Kind, start: Int, end: Int, value: Double) {
        (self.id, self.kind, self.start, self.end, self.value) = (id, kind, start, end, value)
    }
}

public enum FromWatch: Equatable, Sendable {
    case hello(WatchInfo)
    case status(WatchStatus)
    case findPhone(on: Bool)
    case appSeen(id: String, name: String)
    /// `lastID` covers rows of kinds this version doesn't know, so they are still confirmed.
    case health(samples: [Sample], lastID: Int)

    /// Nil for anything malformed or from a newer version, which is ignored.
    public static func parse(_ data: Data) -> FromWatch? {
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = o["t"] as? String else { return nil }
        let decoder = JSONDecoder()
        switch type {
        case "hello": return (try? decoder.decode(WatchInfo.self, from: data)).map(FromWatch.hello)
        case "status": return (try? decoder.decode(WatchStatus.self, from: data)).map(FromWatch.status)
        case "find.phone": return (o["on"] as? Bool).map { .findPhone(on: $0) }
        case "app.seen":
            guard let id = o["id"] as? String, let name = o["name"] as? String else { return nil }
            return .appSeen(id: id, name: name)
        case "health":
            guard let rows = o["items"] as? [[Any]] else { return nil }
            var lastID = 0
            var samples: [Sample] = []
            for row in rows {
                guard row.count >= 5, let id = (row[0] as? NSNumber)?.intValue else { return nil }
                lastID = max(lastID, id)
                guard let kind = (row[1] as? String).flatMap(Sample.Kind.init(rawValue:)),
                      let start = (row[2] as? NSNumber)?.intValue, let end = (row[3] as? NSNumber)?.intValue,
                      let value = (row[4] as? NSNumber)?.doubleValue, end >= start, value > 0 else { continue }
                samples.append(Sample(id: id, kind: kind, start: start, end: end, value: value))
            }
            return .health(samples: samples, lastID: lastID)
        default: return nil
        }
    }
}
