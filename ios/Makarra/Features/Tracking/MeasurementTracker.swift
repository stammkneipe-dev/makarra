import Charts
import SwiftUI

/// The Maße page of the Tracking tab: one kind's trend, the measurements, and the add sheet.
struct MeasurementTrackerPage: View {
    let measurements: MeasurementModel
    /// Set by the toolbar or an intent; the sheet that also edits entries stays one sheet.
    @Binding var adding: Bool
    @State private var editing: MeasurementTarget?

    var body: some View {
        List {
            Section {
                kindPicker
                if let trend = measurements.trend, !trend.points.isEmpty {
                    MeasurementTrendCard(trend: trend)
                }
            }
            .listRowBackground(Color.surface)
            switch measurements.entries {
            case .loading:
                Section("Messungen") { Text("Lädt …").typeRole(.subhead) }
                    .listRowBackground(Color.surface)
            case .failed(let error):
                LoadFailedView(error: error) { await measurements.refresh() }
                    .listRowBackground(Color.clear)
            case .loaded(let entries):
                Section("Messungen") {
                    if entries.isEmpty {
                        TrackerEmptyState(
                            tracker: .measurements,
                            title: String(localized: "Noch keine Messung"),
                            message: String(localized: "Trag Taille, Brust oder Arme ein, dann erscheint hier der Trend.")
                        ) {
                            editing = .new
                        }
                    }
                    ForEach(entries) { entry in
                        Button { editing = .edit(entry) } label: { MeasurementRow(entry: entry) }
                            .buttonStyle(.plain)
                    }
                    .onDelete { offsets in
                        let doomed = offsets.map { entries[$0] }
                        Task { for entry in doomed { await measurements.delete(entry) } }
                    }
                }
                .listRowBackground(Color.surface)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .task { if measurements.entries.value == nil { await measurements.refresh() } }
        .refreshable { await measurements.refresh() }
        .onChange(of: adding, initial: true) { _, requested in
            guard requested else { return }
            adding = false
            editing = .new
        }
        .sheet(item: $editing) { target in
            MeasurementSheet(measurements: measurements, target: target) { next in editing = next }
        }
        .logErrorAlert(measurements.error) { measurements.clearError() }
    }

    private var kindPicker: some View {
        Picker(
            "Körperteil",
            selection: Binding(
                get: { measurements.kind },
                set: { next in Task { await measurements.select(next) } }
            )
        ) {
            ForEach(MeasurementKind.allCases) { kind in
                Text(kind.title).tag(kind.rawValue)
            }
        }
    }
}

enum MeasurementTarget: Identifiable, Equatable {
    case new
    case edit(Measurement)

    var id: String {
        switch self {
        case .new: "new"
        case .edit(let entry): entry.id
        }
    }
}

private struct MeasurementTrendCard: View {
    let trend: MeasurementTrend

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            if let latest = trend.latest {
                Text(MeasurementFormat.cm(latest.valueCm))
                    .typeRole(.display)
                    .foregroundStyle(Color.stahl)
            }
            let domain = WeightChart.domain(trend.points.map(\.valueCm))
            Chart(trend.points) { point in
                // Anchored at the domain floor: an area down to 0 would force 0 into the scale.
                AreaMark(
                    x: .value("Datum", point.measuredOn.description),
                    yStart: .value("cm", domain.lowerBound),
                    yEnd: .value("cm", point.valueCm)
                )
                .foregroundStyle(Color.stahl.opacity(Theme.Size.trendAreaOpacity))
                LineMark(
                    x: .value("Datum", point.measuredOn.description),
                    y: .value("cm", point.valueCm)
                )
                .foregroundStyle(Color.stahl)
                .lineStyle(StrokeStyle(lineWidth: Theme.Size.lineTrend))
            }
            .chartXAxis(.hidden)
            .chartYScale(domain: domain)
            .chartYAxis { AxisMarks(values: .automatic(desiredCount: 3)) }
            .frame(height: Theme.Size.chartProgress)
            .accessibilityLabel("Maßverlauf")
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Theme.Space.row) { chips }
                VStack(alignment: .leading, spacing: Theme.Space.row) { chips }
            }
        }
        .padding(.vertical, Theme.Space.row)
    }

    @ViewBuilder
    private var chips: some View {
        if let window = MeasurementFormat.signedCm(trend.windowDeltaCm) {
            MeasurementChip(text: String(localized: "\(window) im Fenster"))
        }
        if let slope = MeasurementFormat.signedCm(trend.slopeCmPerWeek) {
            MeasurementChip(text: String(localized: "ca. \(slope)/Woche"))
        }
    }
}

private struct MeasurementChip: View {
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

private struct MeasurementRow: View {
    let entry: Measurement

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(entry.measuredOn.name())
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Text(MeasurementKind.title(of: entry.kind))
                .typeRole(.body)
            Spacer(minLength: 0)
            Text(MeasurementFormat.cm(entry.valueCm))
                .typeRole(.body)
                .monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
    }
}

/// Create or edit one measurement. A taken day and kind offers the existing entry instead.
private struct MeasurementSheet: View {
    let measurements: MeasurementModel
    let target: MeasurementTarget
    let switchTo: (MeasurementTarget?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var date = Date()
    @State private var kind = MeasurementKind.waist.rawValue
    @State private var text = ""
    @State private var notes = ""
    @State private var saving = false
    @State private var failure: String?
    @State private var takenID: String?
    @State private var takenEntry: Measurement?

    var body: some View {
        NavigationStack {
            Form {
                if case .edit(let entry) = target {
                    LabeledContent("Datum", value: entry.measuredOn.name())
                    LabeledContent("Körperteil", value: MeasurementKind.title(of: entry.kind))
                } else {
                    DatePicker("Datum", selection: $date, in: ...Date(), displayedComponents: .date)
                        .environment(\.timeZone, CalendarDate.berlin)
                    Picker("Körperteil", selection: $kind) {
                        ForEach(MeasurementKind.allCases) { kind in
                            Text(kind.title).tag(kind.rawValue)
                        }
                    }
                }
                LabeledContent("Maß") {
                    HStack(spacing: Theme.Space.unit) {
                        TextField("0", text: $text).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                        Text("cm").foregroundStyle(Color.inkSecondary)
                    }
                }
                TextField("Notiz", text: $notes, axis: .vertical)
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
                if let existing = takenEntry ?? takenID.flatMap({ measurements.entry(id: $0) }) {
                    Button("Bestehende Messung bearbeiten") { switchTo(.edit(existing)) }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(isNew ? "Maß eintragen" : "Messung")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm) { Task { await save() } }
                        .disabled(saving)
                }
            }
            .onAppear(perform: prefill)
        }
    }

    private var isNew: Bool { target == .new }

    private func prefill() {
        if case .edit(let entry) = target {
            kind = entry.kind
            text = MeasurementInput.text(for: entry.valueCm)
            notes = entry.notes ?? ""
        }
    }

    private func save() async {
        guard let value = MeasurementInput.parse(text) else {
            failure = String(localized: "Maß von 1 bis 500 cm.")
            return
        }
        saving = true
        defer { saving = false }
        let note = notes.isEmpty ? nil : notes
        let outcome: SaveOutcome
        switch target {
        case .new:
            guard let day = CalendarDate.today(now: date) else { return }
            outcome = await measurements.create(on: day, kind: kind, valueCm: value, notes: note)
        case .edit(let entry):
            outcome = await measurements.update(entry, valueCm: value, notes: note)
        }
        switch outcome {
        case .saved: dismiss()
        case .dateTaken(let id):
            failure = String(localized: "Für diesen Tag gibt es dieses Maß schon.")
            takenID = id
            takenEntry = nil
            if let id { takenEntry = await measurements.resolveEntry(id: id) }
        case .failed(let error): failure = error.userMessage
        }
    }
}
