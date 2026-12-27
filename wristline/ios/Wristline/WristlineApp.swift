import SwiftUI

@main
struct WristlineApp: App {
    @State private var model = WatchModel.make()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(.brass)
        }
    }
}

struct RootView: View {
    @Environment(WatchModel.self) private var model
    @State private var tab = ProcessInfo.processInfo.environment["WRISTLINE_TAB"] ?? "watch"

    var body: some View {
        if model.isPaired {
            TabView(selection: $tab) {
                HomeView().tabItem { Label("Watch", systemImage: "applewatch.side.right") }.tag("watch")
                NotificationsView().tabItem { Label("Notifications", systemImage: "bell") }.tag("notifications")
                HealthView().tabItem { Label("Health", systemImage: "heart") }.tag("health")
            }
        } else {
            PairingView()
        }
    }
}
