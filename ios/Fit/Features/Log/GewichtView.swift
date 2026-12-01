import Charts
import SwiftUI

/// The Gewicht tab: the 26-week trend, the weigh-ins, and "Wiegen".
struct GewichtView: View {
    @State private var weight: WeightModel
    @State private var editing: WeighInTarget?

    init(app: LoginState) {
        _weight = State(initialValue: WeightModel(app: app))
    }

    var body: some View {
        NavigationStack {
            List {
                if weight.health.isAvailable, !weight.health.isConnected(.bodyMass) {
                    HealthConnectRow(text: "Wiegungen deiner Waage aus Apple Health übernehmen") {
                        await weight.connectHealth()
                    }
                }
                if let trend = weight.trend, !trend.points.isEmpty {
                    Section { TrendCard(trend: trend) }
                        .listRowBackground(Color.surface)
                }
                Section("Wiegungen") {
                    if weight.entries.isEmpty {
                        Text("Noch nichts geloggt")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    ForEach(weight.entries) { entry in
                        Button { editing = .edit(entry) } label: { WeighInRow(entry: entry) }
                            .buttonStyle(.plain)
                    }
                    .onDelete { offsets in
                        let doomed = offsets.map { weight.entries[$0] }
                        Task { for entry in doomed { await weight.delete(entry) } }
                    }
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.gewicht.title)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { editing = .new } label: { Label("Wiegen", systemImage: "scalemass") }
                }
            }
            .task { await weight.refresh() }
            .refreshable { await weight.refresh() }
            .sheet(item: $editing) { target in
                WeighInSheet(weight: weight, target: target) { next in editing = next }
            }
            .logErrorAlert(weight.error) { weight.clearError() }
        }
    }
}

enum WeighInTarget: Identifiable, Equatable {
    case new
    case edit(Bodyweight)

    var id: String {
        switch self {
        case .new: "new"
        case .edit(let entry): entry.id
        }
    }
}

private struct TrendCard: View {
    let trend: TrendResponse

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            if let latest = trend.latest {
                Text(LogFormat.kg(latest.weightKg))
                    .typeRole(.display)
                    .foregroundStyle(Color.stahl)
            }
            Chart(trend.points) { point in
                AreaMark(x: .value("Datum", point.measuredOn.description), y: .value("kg", point.weightKg))
                    .foregroundStyle(Color.stahl.opacity(Theme.Size.trendAreaOpacity))
                LineMark(x: .value("Datum", point.measuredOn.description), y: .value("kg", point.weightKg))
                    .foregroundStyle(Color.stahl)
                    .lineStyle(StrokeStyle(lineWidth: Theme.Size.lineTrend))
            }
            .chartXAxis(.hidden)
            .chartYScale(domain: .automatic(includesZero: false))
            .frame(height: Theme.Size.chartProgress)
            HStack(spacing: Theme.Space.row) {
                if let window = LogFormat.signedKg(trend.windowDeltaKg) {
                    Chip(text: window + " im Fenster")
                }
                if let slope = LogFormat.signedKg(trend.slopeKgPerWeek) {
                    Chip(text: "ca. " + slope + "/Woche")
                }
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

private struct Chip: View {
    let text: String

    var body: some View {
        Text(text)
            .typeRole(.caption)
            .foregroundStyle(Color.inkSecondary)
            .padding(.horizontal, Theme.Space.row)
            .padding(.vertical, Theme.Space.unit)
            .background(Color.stahlSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.chip))
    }
}

private struct WeighInRow: View {
    let entry: Bodyweight

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(entry.measuredOn.description)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .monospacedDigit()
            Text(LogFormat.kg(entry.weightKg))
                .typeRole(.body)
                .monospacedDigit()
            Spacer()
            if let notes = entry.notes {
                Text(notes)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkTertiary)
                    .lineLimit(1)
            }
        }
        .contentShape(Rectangle())
    }
}

/// Create or edit one weigh-in. A taken date offers the existing entry instead.
private struct WeighInSheet: View {
    let weight: WeightModel
    let target: WeighInTarget
    let switchTo: (WeighInTarget?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var date = Date()
    @State private var text = ""
    @State private var notes = ""
    @State private var saving = false
    @State private var failure: String?
    @State private var takenID: String?

    var body: some View {
        NavigationStack {
            Form {
                if case .edit(let entry) = target {
                    LabeledContent("Datum", value: entry.measuredOn.description)
                } else {
                    DatePicker("Datum", selection: $date, in: ...Date(), displayedComponents: .date)
                }
                LabeledContent("Gewicht") {
                    HStack(spacing: Theme.Space.unit) {
                        TextField("0", text: $text).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                        Text("kg").foregroundStyle(Color.inkSecondary)
                    }
                }
                TextField("Notiz", text: $notes, axis: .vertical)
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
                if let takenID, let existing = weight.entry(id: takenID) {
                    Button("Bestehende Wiegung bearbeiten") { switchTo(.edit(existing)) }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(isNew ? "Wiegen" : "Wiegung")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Abbrechen") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern") { Task { await save() } }.disabled(saving)
                }
            }
            .onAppear(perform: prefill)
        }
    }

    private var isNew: Bool { target == .new }

    private func prefill() {
        if case .edit(let entry) = target {
            text = WeightInput.text(for: entry.weightKg)
            notes = entry.notes ?? ""
        }
    }

    private func save() async {
        guard case .value(let kg) = WeightInput.parse(text), (30...300).contains(kg) else {
            failure = "Gewicht von 30 bis 300 kg."
            return
        }
        saving = true
        defer { saving = false }
        let note = notes.isEmpty ? nil : notes
        let outcome: SaveOutcome
        switch target {
        case .new:
            guard let day = CalendarDate.today(now: date) else { return }
            outcome = await weight.create(on: day, weightKg: kg, notes: note, measuredAt: date)
        case .edit(let entry):
            outcome = await weight.update(entry, weightKg: kg, notes: note)
        }
        switch outcome {
        case .saved: dismiss()
        case .dateTaken(let id):
            failure = "Für diesen Tag gibt es schon eine Wiegung."
            takenID = id
        case .failed(let error): failure = error.userMessage
        }
    }
}
