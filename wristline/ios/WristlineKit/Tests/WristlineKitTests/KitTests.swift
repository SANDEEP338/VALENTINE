import XCTest
@testable import WristlineKit

final class KitTests: XCTestCase {
    func testMatchesTheSharedVectors() throws {
        struct File: Decodable { struct V: Decodable { let mtuPayload: Int, message: String, frames: [String] }; let frames: [V] }
        let url = URL(fileURLWithPath: #filePath).appendingPathComponent("../../../../../protocol/vectors.json").standardized
        for v in try JSONDecoder().decode(File.self, from: Data(contentsOf: url)).frames {
            let frames = Framing.split(Data(v.message.utf8), maxFrame: v.mtuPayload)
            XCTAssertEqual(frames.map { $0.map { String(format: "%02x", $0) }.joined() }, v.frames)
            var a = Framing.Assembler()
            XCTAssertEqual(frames.compactMap { a.add($0) }, [Data(v.message.utf8)])
        }
    }

    func testLongMessagesAndGaps() {
        let message = Data((0..<5000).map { UInt8(truncatingIfNeeded: $0) })
        let frames = Framing.split(message, maxFrame: 20)
        var a = Framing.Assembler()
        XCTAssertEqual(frames.compactMap { a.add($0) }, [message])
        _ = a.add(frames[0])
        XCTAssertNil(a.add(frames[2]))
        XCTAssertNil(a.add(frames.last!))
        XCTAssertEqual(frames.compactMap { a.add($0) }, [message])
        XCTAssertNil(a.add(Data()))
    }

    func testEncodesCommands() {
        XCTAssertEqual(String(decoding: ToWatch.find(on: true).encoded(), as: UTF8.self), #"{"on":true,"t":"find"}"#)
        var p = Prefs(); p.blocked = ["b", "a"]; p.calls = false
        XCTAssertEqual(String(decoding: ToWatch.prefs(p).encoded(), as: UTF8.self),
                       #"{"blocked":["a","b"],"calls":false,"health":true,"notify":true,"t":"prefs"}"#)
    }

    /// Text exactly as the watch app's org.json writes it.
    func testParsesWatchMessages() {
        func p(_ s: String) -> FromWatch? { .parse(Data(s.utf8)) }
        XCTAssertEqual(p(#"{"t":"status","battery":81,"charging":false,"freeMB":7000,"totalMB":16000,"ancs":true,"ams":true,"finding":false,"time":100,"tz":0,"missing":["calls"]}"#),
                       .status(WatchStatus(battery: 81, charging: false, freeMB: 7000, totalMB: 16000, ancs: true, ams: true, finding: false, time: 100, tz: 0, missing: ["calls"])))
        XCTAssertEqual(p(#"{"t":"health","items":[[4,"steps",10,20,33],[5,"future",10,20,1],[6,"hr",60,60,71.5]],"more":true}"#),
                       .health(samples: [Sample(id: 4, kind: .steps, start: 10, end: 20, value: 33), Sample(id: 6, kind: .hr, start: 60, end: 60, value: 71.5)], lastID: 6))
        XCTAssertEqual(p(#"{"t":"app.seen","id":"com.x","name":"X"}"#), .appSeen(id: "com.x", name: "X"))
        for junk in ["", "x", "{}", #"{"t":"new"}"#, #"{"t":"status"}"#] { XCTAssertNil(p(junk)) }
    }

    func testLedgerCountsEachSampleOnce() {
        var l = HealthLedger()
        let batch = [Sample(id: 1, kind: .steps, start: 3600, end: 3700, value: 100), Sample(id: 2, kind: .hr, start: 3660, end: 3660, value: 60),
                     Sample(id: 3, kind: .hr, start: 7300, end: 7300, value: 90)]
        l.add(batch, from: "w"); l.add(batch, from: "w")
        let t = l.total(from: Date(timeIntervalSince1970: 0), to: Date(timeIntervalSince1970: 86400))
        XCTAssertEqual(t.steps, 100)
        XCTAssertEqual([t.hrMin, t.hrMax, t.hrAverage], [60, 90, 75])
        XCTAssertEqual(l.latestHR, 90)
        l.add([Sample(id: 1, kind: .steps, start: 3600, end: 3700, value: 5)], from: "reinstalled")
        XCTAssertEqual(l.total(from: Date(timeIntervalSince1970: 0), to: Date(timeIntervalSince1970: 86400)).steps, 105)
    }

    func testDaysAreCalendarDays() {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(identifier: "UTC")!
        var l = HealthLedger()
        l.add([Sample(id: 1, kind: .steps, start: 86400 + 60, end: 86400 + 90, value: 7)], from: "w")
        let d = l.days(3, now: Date(timeIntervalSince1970: 2 * 86400 + 5), calendar: c)
        XCTAssertEqual(d.map(\.total.steps), [0, 7, 0])
    }

    func testClockAndNames() {
        var s = WatchStatus(battery: 1, charging: false, freeMB: 1, totalMB: 1, ancs: false, ams: false, finding: false, time: 1000, tz: 3600, missing: [])
        XCTAssertNil(s.clockProblem(now: 1060, phoneTZ: 3600))
        XCTAssertNotNil(s.clockProblem(now: 1000, phoneTZ: 0))
        s.time = 5000
        XCTAssertNotNil(s.clockProblem(now: 1000, phoneTZ: 3600))
        XCTAssertEqual(WatchInfo(id: "", model: "SM-R960", os: "", app: "").displayName, "Galaxy Watch6 Classic")
    }
}
