import SwiftUI

extension Color {
    static let brass = Color("AccentColor")
    static let ink = Color(red: 0.078, green: 0.09, blue: 0.11)
    static let brassOnInk = Color(red: 0.91, green: 0.69, blue: 0.294)
    static let paper = Color(red: 0.965, green: 0.945, blue: 0.906)
}

/// Sixty bezel ticks, `fraction` of them lit. Shared with the watch app.
struct BezelTicks: View {
    var fraction: Double

    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let outer = min(size.width, size.height) / 2 - 2
            for i in 0..<60 {
                let angle = Double(i * 6 - 90) * .pi / 180
                let length: CGFloat = i % 5 == 0 ? outer * 0.12 : outer * 0.07
                var p = Path()
                p.move(to: CGPoint(x: center.x + cos(angle) * outer, y: center.y + sin(angle) * outer))
                p.addLine(to: CGPoint(x: center.x + cos(angle) * (outer - length), y: center.y + sin(angle) * (outer - length)))
                context.stroke(p, with: .color(Double(i) < fraction * 60 ? .brassOnInk : .white.opacity(0.2)),
                               style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
            }
        }
        .accessibilityHidden(true)
    }
}

/// A round dial, as on the watch.
struct Dial<Content: View>: View {
    var fraction: Double
    @ViewBuilder var content: Content

    var body: some View {
        ZStack {
            Circle().fill(Color.ink)
            BezelTicks(fraction: fraction).padding(10)
            VStack(spacing: 2) { content }.foregroundStyle(Color.paper).padding(44)
        }
        .frame(width: 220, height: 220)
    }
}

/// A problem and what to do about it.
struct FixRow: View {
    let title: String
    let detail: String
    var button: String?
    var action: () -> Void = {}

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(title, systemImage: "exclamationmark.triangle.fill").font(.headline).symbolRenderingMode(.multicolor)
            Text(detail).font(.subheadline).foregroundStyle(.secondary)
            if let button { Button(button, action: action).buttonStyle(.bordered).padding(.top, 2) }
        }
        .padding(.vertical, 4)
    }
}

@MainActor
func openAppSettings() {
    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
}
