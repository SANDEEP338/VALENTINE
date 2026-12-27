import SwiftUI

struct NotificationsView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            List {
                Section {
                    Toggle("Show on the watch", isOn: $model.prefs.notify)
                    Toggle("Incoming calls", isOn: $model.prefs.calls)
                } footer: {
                    Text("Answer or decline on the watch, and clear a notification in both places at once. iOS doesn't let other watches reply to messages.")
                }
                Section {
                    if model.apps.isEmpty {
                        Text("Apps appear here after they send their first notification.").foregroundStyle(.secondary)
                    }
                    ForEach(model.apps) { app in
                        Toggle(app.name, isOn: Binding {
                            !model.prefs.blocked.contains(app.id)
                        } set: { on in
                            if on { model.prefs.blocked.remove(app.id) } else { model.prefs.blocked.insert(app.id) }
                        })
                    }
                } header: {
                    Text("Apps")
                }
                .disabled(!model.prefs.notify)
            }
            .navigationTitle("Notifications")
        }
    }
}
