import Charts
import SwiftUI
import WristlineKit

struct HealthView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        @Bindable var model = model
        let days = model.ledger.days(7, now: .now, calendar: .current)
        let today = days.last?.total ?? .init()
        NavigationStack {
            List {
                Section("Steps") {
                    VStack(alignment: .leading, spacing: 12) {
                        figure(Int(today.steps).formatted(), "today")
                        Chart(days, id: \.day) { d in
                            BarMark(x: .value("Day", d.day, unit: .day), y: .value("Steps", d.total.steps), width: .ratio(0.6))
                                .foregroundStyle(Calendar.current.isDateInToday(d.day) ? Color.brass : Color.brass.opacity(0.4))
                                .clipShape(UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4))
                        }
                        .chartXAxis { AxisMarks(values: .stride(by: .day)) { _ in AxisValueLabel(format: .dateTime.weekday(.narrow), centered: true) } }
                        .frame(height: 150)
                    }
                    .padding(.vertical, 6)
                    if today.distance > 0 {
                        LabeledContent("Distance today", value: Measurement(value: today.distance, unit: UnitLength.meters).formatted(.measurement(width: .abbreviated, usage: .road)))
                    }
                }
                Section("Heart rate") {
                    if let latest = model.ledger.latestHR, let time = model.ledger.latestHRTime {
                        figure("\(Int(latest.rounded()))", "bpm, \(Date(timeIntervalSince1970: Double(time)).formatted(.relative(presentation: .named)))")
                    } else {
                        Text("No readings yet.").foregroundStyle(.secondary)
                    }
                    if today.hrCount > 0 {
                        LabeledContent("Range today", value: "\(Int(today.hrMin.rounded()))–\(Int(today.hrMax.rounded())) bpm")
                    }
                }
                Section {
                    Toggle("Collect on the watch", isOn: $model.prefs.health)
                    Toggle("Copy to Apple Health", isOn: Binding { model.writesToAppleHealth } set: { on in Task { await model.setAppleHealth(on) } })
                        .disabled(model.isDemo)
                    if let e = model.healthError { Text(e).font(.subheadline).foregroundStyle(.red) }
                } footer: {
                    Text("Data goes from the watch straight to this iPhone, nowhere else. Sleep, ECG, blood pressure and body composition stay inside Samsung Health, which other apps can't read. Not for medical use.")
                }
            }
            .navigationTitle("Health")
        }
    }

    private func figure(_ value: String, _ unit: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(value).font(.system(size: 34, weight: .semibold, design: .rounded)).monospacedDigit()
            Text(unit).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}
