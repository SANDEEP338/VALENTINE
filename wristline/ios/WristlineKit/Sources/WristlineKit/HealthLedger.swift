import Foundation

/// Hourly totals for the app's own charts. Works even when Apple Health access is off.
public struct HealthLedger: Codable, Equatable, Sendable {
    public struct Hour: Codable, Equatable, Sendable {
        public var steps = 0.0
        public var distance = 0.0
        public var hrSum = 0.0
        public var hrCount = 0
        public var hrMin = 0.0
        public var hrMax = 0.0
        public init() {}
        public var hrAverage: Double? { hrCount > 0 ? hrSum / Double(hrCount) : nil }
    }

    /// Keyed by epoch seconds at the start of the hour.
    public private(set) var hours: [Int: Hour] = [:]
    /// Highest sample id counted, per watch install, so a resent batch adds nothing.
    public private(set) var lastID: [String: Int] = [:]
    public private(set) var latestHR: Double?
    public private(set) var latestHRTime: Int?

    static let keepDays = 30

    public init() {}

    public mutating func add(_ samples: [Sample], from watchID: String) {
        let seen = lastID[watchID] ?? 0
        for s in samples where s.id > seen {
            let key = s.start - s.start % 3600
            var h = hours[key] ?? Hour()
            switch s.kind {
            case .steps: h.steps += s.value
            case .distance: h.distance += s.value
            case .hr:
                h.hrMin = h.hrCount == 0 ? s.value : min(h.hrMin, s.value)
                h.hrMax = max(h.hrMax, s.value)
                h.hrSum += s.value
                h.hrCount += 1
                if s.start >= latestHRTime ?? 0 { (latestHR, latestHRTime) = (s.value, s.start) }
            }
            hours[key] = h
            lastID[watchID] = max(lastID[watchID] ?? 0, s.id)
        }
        if let newest = hours.keys.max() {
            hours = hours.filter { $0.key > newest - Self.keepDays * 86400 }
        }
    }

    public func total(from start: Date, to end: Date) -> Hour {
        let range = Int(start.timeIntervalSince1970)..<Int(end.timeIntervalSince1970)
        return hours.filter { range.contains($0.key) }.values.reduce(into: Hour()) { t, h in
            t.steps += h.steps
            t.distance += h.distance
            guard h.hrCount > 0 else { return }
            t.hrMin = t.hrCount == 0 ? h.hrMin : min(t.hrMin, h.hrMin)
            t.hrMax = max(t.hrMax, h.hrMax)
            t.hrSum += h.hrSum
            t.hrCount += h.hrCount
        }
    }

    /// One entry per calendar day, oldest first, ending with the day of `now`.
    public func days(_ count: Int, now: Date, calendar: Calendar) -> [(day: Date, total: Hour)] {
        let today = calendar.startOfDay(for: now)
        return (0..<count).reversed().compactMap { back in
            guard let day = calendar.date(byAdding: .day, value: -back, to: today),
                  let end = calendar.date(byAdding: .day, value: 1, to: day) else { return nil }
            return (day, total(from: day, to: end))
        }
    }
}
