import Charts
import SwiftUI

/// The Gewicht page of the Tracking tab: the 26-week trend, the weigh-ins, and "Wiegen".
struct WeightTrackerPage: View {
    let weight: WeightModel
    /// Set by the toolbar or an intent; turned into a new weigh-in here, so the sheet that also
    /// edits and switches entries stays one sheet.
    @Binding var adding: Bool
    @State private var editing: WeighInTarget?

    var body: some View {
        List {
            if weight.health.isAvailable, !weight.healthConnected {
                HealthConnectRow(text: HealthPermissionCopy.bodyMass) {
                    await weight.connectHealth()
                }
            } else if weight.healthConnected, weight.healthQuiet {
                Section {
                    Label(WeightModel.quietHint, systemImage: "heart.slash")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                .listRowBackground(Color.surface)
            }
            switch weight.log {
            case .loading:
                if let trend = PlaceholderData.trend {
                    Section { TrendCard(trend: trend).loadingPlaceholder() }
                        .listRowBackground(Color.surface)
                }
                Section("Wiegungen") {
                    ForEach(PlaceholderData.weighIns) { WeighInRow(entry: $0).loadingPlaceholder() }
                }
                .listRowBackground(Color.surface)
            case .failed(let error):
                LoadFailedView(error: error) { await weight.refresh() }
                    .listRowBackground(Color.clear)
            case .loaded(let log):
                if let trend = log.trend, !trend.points.isEmpty {
                    Section { TrendCard(trend: trend) }
                        .listRowBackground(Color.surface)
                }
                Section("Wiegungen") {
                    if log.entries.isEmpty {
                        TrackerEmptyState(tracker: .weight, title: String(localized: "Noch keine Wiegung"), message: String(localized: "Trag dein Gewicht ein, dann erscheint hier der Trend.")) {
                            editing = .new
                        }
                    }
                    ForEach(log.entries) { entry in
                        Button { editing = .edit(entry) } label: {
                            WeighInRow(entry: entry)
                                .accessibilityRepresentation { EmptyView() }
                                .accessibilityHidden(true)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel([entry.measuredOn.name(), LogFormat.kg(entry.weightKg), entry.notes].compactMap { $0 }.joined(separator: ", "))
                    }
                    .onDelete { offsets in
                        let doomed = offsets.map { log.entries[$0] }
                        Task { for entry in doomed { await weight.delete(entry) } }
                    }
                }
                .listRowBackground(Color.surface)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .contentMargins(.bottom, 120, for: .scrollContent)
        .task { if weight.log.value == nil { await weight.refresh() } }
        .refreshable { await weight.refresh() }
        .onChange(of: adding, initial: true) { _, requested in
            guard requested else { return }
            adding = false
            editing = .new
        }
        .sheet(item: $editing) { target in
            WeighInSheet(weight: weight, target: target) { next in editing = next }
        }
        .logErrorAlert(weight.error) { weight.clearError() }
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
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            if let latest = trend.latest {
                Text(LogFormat.kg(latest.weightKg))
                    .typeRole(.display)
                    .foregroundStyle(Color.stahl)
            }
            let domain = WeightChart.domain(trend.points.map(\.weightKg))
            Chart(trend.points) { point in
                // Anchored at the domain floor: an area down to 0 forces 0 into the scale and flattens the line.
                AreaMark(
                    x: .value("Datum", point.measuredOn.description),
                    yStart: .value("kg", domain.lowerBound),
                    yEnd: .value("kg", point.weightKg)
                )
                .foregroundStyle(Color.stahl.opacity(Theme.Size.trendAreaOpacity))
                LineMark(x: .value("Datum", point.measuredOn.description), y: .value("kg", point.weightKg))
                    .foregroundStyle(Color.stahl)
                    .lineStyle(StrokeStyle(lineWidth: Theme.Size.lineTrend))
            }
            .chartXAxis(.hidden)
            .chartYScale(domain: domain)
            // Large labels stack on top of each other in the fixed height; two ticks still give the range.
            .chartYAxis {
                AxisMarks(values: .automatic(desiredCount: dynamicTypeSize.isAccessibilitySize ? 2 : 5))
            }
            .frame(height: Theme.Size.chartProgress)
            .accessibilityLabel("Gewichtsverlauf")
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Theme.Space.row) { chips }
                VStack(alignment: .leading, spacing: Theme.Space.row) { chips }
            }
        }
    }

    @ViewBuilder
    private var chips: some View {
        if let window = LogFormat.signedKg(trend.windowDeltaKg) {
            Chip(text: String(localized: "\(window) im Fenster"))
        }
        if let slope = LogFormat.signedKg(trend.slopeKgPerWeek) {
            Chip(text: String(localized: "ca. \(slope)/Woche"))
        }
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

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        layout {
            Text(entry.measuredOn.name())
                .typeRole(.footnote)
                .foregroundStyle(Color.ink)
            Text(LogFormat.kg(entry.weightKg))
                .typeRole(.body)
                .monospacedDigit()
            Spacer(minLength: 0)
            if let notes = entry.notes {
                Text(notes)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkTertiary)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? 3 : 1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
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
    @State private var takenEntry: Bodyweight?

    var body: some View {
        NavigationStack {
            Form {
                if case .edit(let entry) = target {
                    LabeledContent("Datum", value: entry.measuredOn.name())
                } else {
                    DatePicker("Datum", selection: $date, in: ...Date(), displayedComponents: .date)
                        .environment(\.timeZone, CalendarDate.berlin)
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
                if let existing = takenEntry ?? takenID.flatMap({ weight.entry(id: $0) }) {
                    Button("Bestehende Wiegung bearbeiten") { switchTo(.edit(existing)) }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(isNew ? "Wiegen" : "Wiegung")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm) { Task { await save() } }.disabled(saving)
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
            failure = String(localized: "Gewicht von 30 bis 300 kg.")
            return
        }
        saving = true
        defer { saving = false }
        let note = notes.isEmpty ? nil : notes
        let outcome: SaveOutcome
        switch target {
        case .new:
            guard let day = CalendarDate.today(now: date) else { return }
            outcome = await weight.create(on: day, weightKg: kg, notes: note, measuredAt: day.noon(in: CalendarDate.berlin) ?? date)
        case .edit(let entry):
            outcome = await weight.update(entry, weightKg: kg, notes: note)
        }
        switch outcome {
        case .saved: dismiss()
        case .dateTaken(let id):
            failure = String(localized: "Für diesen Tag gibt es schon eine Wiegung.")
            takenID = id
            takenEntry = nil
            if let id { takenEntry = await weight.resolveEntry(id: id) }
        case .failed(let error): failure = error.userMessage
        }
    }
}
