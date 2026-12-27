import AVFoundation
import UIKit
import UserNotifications

/// Makes the iPhone noticeable when the watch looks for it.
@MainActor
final class PhoneAlerter {
    private static let ids = (0..<10).map { "find-\($0)" }
    private var player: AVAudioPlayer?
    private let center = UNUserNotificationCenter.current()

    func askPermission() async {
        _ = try? await center.requestAuthorization(options: [.alert, .sound])
    }

    func start() {
        if UIApplication.shared.applicationState == .active { play() }
        // In the background iOS allows only notification sounds, so several are queued.
        // They follow the ring/silent switch; Apple gives few apps a way around that.
        for (i, id) in Self.ids.enumerated() {
            let c = UNMutableNotificationContent()
            c.title = "Your watch is looking for this iPhone"
            c.sound = .defaultRingtone
            center.add(UNNotificationRequest(identifier: id, content: c,
                                             trigger: UNTimeIntervalNotificationTrigger(timeInterval: 0.5 + Double(i) * 4, repeats: false)))
        }
    }

    func stop() {
        player?.stop()
        player = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        center.removePendingNotificationRequests(withIdentifiers: Self.ids)
        center.removeDeliveredNotifications(withIdentifiers: Self.ids)
    }

    private func play() {
        // .playback is heard even with the silent switch on.
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        try? AVAudioSession.sharedInstance().setActive(true)
        player = try? AVAudioPlayer(data: Self.tone())
        player?.numberOfLoops = 20
        player?.play()
    }

    /// Two beeps and a pause, as a WAV file in memory.
    static func tone() -> Data {
        let rate = 22_050
        let samples = (0..<rate).map { i -> Int16 in
            let t = Double(i) / Double(rate)
            let on = t < 0.18 || (0.28..<0.46).contains(t)
            return on ? Int16(sin(2 * .pi * 1_320 * t) * 26_000) : 0
        }
        var d = Data()
        func put<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        d.append(Data("RIFF".utf8)); put(UInt32(36 + samples.count * 2)); d.append(Data("WAVEfmt ".utf8))
        put(UInt32(16)); put(UInt16(1)); put(UInt16(1)); put(UInt32(rate)); put(UInt32(rate * 2)); put(UInt16(2)); put(UInt16(16))
        d.append(Data("data".utf8)); put(UInt32(samples.count * 2)); samples.forEach { put($0) }
        return d
    }
}
