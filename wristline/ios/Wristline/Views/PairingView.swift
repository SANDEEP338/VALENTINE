import SwiftUI
import WristlineKit

struct PairingView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        VStack(spacing: 24) {
            Spacer()
            Dial(fraction: model.link == .scanning || model.link == .connecting ? 1 : 0) {
                Image(systemName: "applewatch.radiowaves.left.and.right").font(.system(size: 52, weight: .light))
            }
            VStack(spacing: 8) {
                Text(title).font(.title2.bold())
                Text(detail).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
            if model.link == .scanning {
                ForEach(model.found) { w in
                    Button { model.connect(w) } label: {
                        HStack {
                            Text(WatchInfo(id: "", model: w.model, os: "", app: "").displayName)
                            Spacer()
                            Text("Connect").fontWeight(.semibold)
                        }
                        .padding(.vertical, 6)
                    }
                    .buttonStyle(.bordered)
                }
            }
            Spacer()
            footer
        }
        .padding(24)
        .onDisappear { model.stopScan() }
    }

    private var title: String {
        switch model.link {
        case .scanning: model.found.isEmpty ? "Looking for your watch…" : "Watch found"
        case .connecting: "Connecting…"
        case .bluetoothOff: "Bluetooth is off"
        case .bluetoothDenied: "Bluetooth access is off"
        case .failed: "Couldn't connect"
        default: "Connect your Galaxy Watch"
        }
    }

    private var detail: String {
        switch model.link {
        case .scanning: "Open Wristline on the watch and keep it next to this iPhone."
        case .connecting: "Accept the pairing request on both devices, then allow the watch to receive notifications."
        case .bluetoothOff: "Turn it on in Control Center or Settings."
        case .bluetoothDenied: "Wristline uses Bluetooth only to talk to your watch."
        case let .failed(why): why
        default: "First install Wristline on the watch and open it there. It should say “Ready to pair”."
        }
    }

    @ViewBuilder private var footer: some View {
        switch model.link {
        case .scanning, .connecting: ProgressView()
        case .bluetoothDenied: big("Open Settings", openAppSettings)
        case .failed: big("Try again") { model.scan() }
        default: big("Find my watch") { model.scan() }
        }
    }

    private func big(_ text: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text).fontWeight(.semibold).foregroundStyle(Color.ink).frame(maxWidth: .infinity).padding(.vertical, 6)
        }
        .buttonStyle(.borderedProminent).tint(.brassOnInk)
    }
}
