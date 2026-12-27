import SwiftUI
import WristlineKit

struct HomeView: View {
    @Environment(WatchModel.self) private var model
    @State private var confirmForget = false

    var body: some View {
        NavigationStack {
            List {
                Section { dial.frame(maxWidth: .infinity).listRowBackground(Color.clear) }
                if model.watchIsCallingPhone {
                    Section { Button("Stop ringing this iPhone") { model.stopRingingPhone() } }
                }
                fixes
                Section {
                    Button {
                        model.ringWatch(!ringing)
                    } label: {
                        Label(ringing ? "Stop ringing the watch" : "Ring my watch", systemImage: ringing ? "bell.slash" : "bell.and.waves.left.and.right")
                    }
                    .disabled(!model.isConnected)
                } footer: {
                    Text("Rings for up to a minute, even if the watch is muted.")
                }
                Section("About the watch") {
                    if let i = model.info {
                        LabeledContent("Model", value: i.displayName == i.model ? i.model : "\(i.displayName) (\(i.model))")
                        LabeledContent("Android version", value: i.os)
                        LabeledContent("Wristline on the watch", value: i.app)
                    }
                    if let s = model.status {
                        LabeledContent("Free storage", value: "\(gb(s.freeMB)) of \(gb(s.totalMB))")
                    }
                    Button("Forget this watch", role: .destructive) { confirmForget = true }
                }
            }
            .navigationTitle(model.info?.displayName ?? "Your watch")
            .navigationBarTitleDisplayMode(.inline)
            .refreshable { model.refresh() }
            .confirmationDialog("Forget this watch?", isPresented: $confirmForget, titleVisibility: .visible) {
                Button("Forget", role: .destructive) { model.forget() }
            } message: {
                Text("To finish, also remove the watch in Settings > Bluetooth. Health history on this iPhone is kept.")
            }
        }
    }

    private var ringing: Bool { model.status?.finding ?? false }
    private func gb(_ mb: Int) -> String { (Double(mb) / 1000).formatted(.number.precision(.fractionLength(1))) + " GB" }

    private var dial: some View {
        Dial(fraction: Double(model.status?.battery ?? 0) / 100) {
            if let s = model.status {
                Text("\(s.battery)%").font(.system(size: 44, weight: .semibold, design: .rounded)).monospacedDigit()
                    .accessibilityLabel("Battery \(s.battery) percent")
                if s.charging { Label("Charging", systemImage: "bolt.fill").font(.caption) }
            }
            Text(stateText).font(.subheadline).opacity(0.75).multilineTextAlignment(.center)
        }
        .opacity(model.isConnected ? 1 : 0.6)
    }

    private var stateText: String {
        switch model.link {
        case .connected: model.isDemo ? "Sample data" : "Connected"
        case .bluetoothOff: "Bluetooth is off"
        case .bluetoothDenied: "No Bluetooth access"
        default: "Out of range"
        }
    }

    @ViewBuilder private var fixes: some View {
        let clock = model.status?.clockProblem(now: Int(Date().timeIntervalSince1970), phoneTZ: TimeZone.current.secondsFromGMT())
        let missing = model.status?.missing ?? []
        Section {
            if model.link == .bluetoothDenied {
                FixRow(title: "Bluetooth access is off", detail: "Wristline can't reach the watch without it.", button: "Open Settings", action: openAppSettings)
            }
            if case let .failed(why) = model.link {
                FixRow(title: "Couldn't connect", detail: why, button: "Try again") { model.retry() }
            }
            if model.isConnected {
                if !model.ancsAllowed || model.status?.ancs == false {
                    FixRow(title: "Notifications aren't shared",
                           detail: "Open Settings > Bluetooth, tap ⓘ next to the watch and turn on Share System Notifications.")
                }
                if !missing.isEmpty {
                    FixRow(title: "The watch needs permission",
                           detail: "Open Wristline on the watch and allow: \(missing.map(name).formatted(.list(type: .and))).")
                }
                if let clock {
                    FixRow(title: "Check the watch's clock", detail: "\(clock) Fix it on the watch in Settings > General > Date and time.")
                }
            }
        }
    }

    private func name(_ permission: String) -> String {
        ["notifications": "notifications", "calls": "phone calls", "activity": "physical activity", "heart": "heart rate all the time"][permission] ?? permission
    }
}
