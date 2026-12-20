import SwiftUI

/// "Anpassen → Trainingstage" or the permanent/week choice of an exercise edit: pick days (or
/// confirm the exercises), read the server's preview with concrete days and units, then apply
/// against its revision. The scope decides whether the series or only this week changes.
struct PlanSeriesSheet: View {
    let edits: PlanEditsModel
    let source: PlanSeriesSource
    let sourceTitle: String
    let today: CalendarDate
    /// The change, minus the new weekdays when the sheet edits them.
    let change: PlanSeriesChange
    /// Current training days of the source, for the program's fixed count and the week hint.
    let currentWeekdays: [Weekday]
    /// The program's sessions per week; nil for a routine.
    let sessionsPerWeek: Int?
    /// Called after a successful apply so the tab reloads week, run and routines.
    let onApplied: () -> Void

    @State private var days: Set<Weekday>
    @State private var scope: PlanSeriesScope
    @State private var preview: PlanSeriesPreview?
    @State private var previewing = false
    @State private var applying = false
    /// Units left out of a week-only change, sent as `skip_plan_ids`.
    @State private var skipped: Set<String> = []
    /// Units the user may leave out, kept across preview reloads so a toggle never vanishes.
    @State private var candidates: [SkipCandidate] = []
    @Environment(\.dismiss) private var dismiss

    init(
        edits: PlanEditsModel,
        source: PlanSeriesSource,
        sourceTitle: String,
        today: CalendarDate,
        change: PlanSeriesChange,
        currentWeekdays: [Weekday],
        sessionsPerWeek: Int? = nil,
        initialScope: PlanSeriesScope = .permanent,
        onApplied: @escaping () -> Void
    ) {
        self.edits = edits
        self.source = source
        self.sourceTitle = sourceTitle
        self.today = today
        self.change = change
        self.currentWeekdays = currentWeekdays
        self.sessionsPerWeek = sessionsPerWeek
        self.onApplied = onApplied
        _days = State(initialValue: Set(currentWeekdays))
        _scope = State(initialValue: initialScope == .week && !edits.canChangeWeekOnly ? .permanent : initialScope)
    }

    private var editsDays: Bool {
        if case .weekdays = change { return true }
        return false
    }

    private var scopes: [PlanSeriesScope] {
        edits.canChangeWeekOnly ? PlanSeriesScope.allCases : [.permanent]
    }

    private var weekStart: CalendarDate? { scope.weekStart(today: today) }

    private var changeNow: PlanSeriesChange {
        switch change {
        case .weekdays: .weekdays(days.sorted())
        case .exercises(let planID, let exercises): .exercises(planID: planID, exercises: exercises)
        }
    }

    /// The program needs exactly its sessions per week; a week-only change must not drop a unit,
    /// because fewer days would put two units on one day. Skipping one unit is the explicit way.
    private var valid: Bool {
        guard editsDays else { return true }
        if scope == .week {
            // Fewer days than units is allowed: the surplus units are left out below.
            return !days.isEmpty
        }
        if let sessionsPerWeek { return days.count == sessionsPerWeek }
        return true
    }

    private var key: PreviewKey {
        PreviewKey(days: days.sorted(), scope: scope, skipped: skipped.sorted())
    }

    var body: some View {
        NavigationStack {
            Form {
                scopeSection
                if editsDays { daysSection }
                previewSection
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Trainingstage")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(scope == .week ? "Diese Woche anwenden" : "Dauerhaft anwenden", systemImage: "checkmark") {
                        apply()
                    }
                    .disabled(!valid || preview == nil || previewing || applying || preview?.conflicts.isEmpty == false)
                }
            }
            .task(id: key) { await loadPreview(debounced: true) }
            .logErrorAlert(edits.conflict == nil ? edits.error : nil) { edits.clearError() }
        }
        .presentationDetents([.large])
    }

    private var scopeSection: some View {
        Section {
            Picker("Gilt für", selection: $scope) {
                ForEach(scopes) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            if scope == .week {
                Text("Nur diese Woche. Trainingsplan und Routine bleiben, wie sie sind.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            } else {
                Text(editsDays
                    ? String(localized: "Die Tage der Serie ändern sich dauerhaft.")
                    : String(localized: "Die Übungen der Serie ändern sich dauerhaft."))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
        } header: {
            Text("Wirkung")
        }
        .listRowBackground(Color.surface)
    }

    private var daysSection: some View {
        Section {
            WeekdayChips(selected: $days)
            if scope == .week, days.count < currentWeekdays.count {
                Text("Weniger Tage: lasse unten einzelne Einheiten aus.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            }
        } header: {
            Text("Trainingstage")
        } footer: {
            if scope == .permanent, let sessionsPerWeek {
                Text("Wähle \(sessionsPerWeek) Tage.")
            } else if scope == .week {
                Text("Nur diese Woche werden die Einheiten auf die neuen Tage verschoben.")
            } else {
                Text("Ab morgen angleichen. Schon erzeugte, unberührte Einheiten wandern mit.")
            }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private var previewSection: some View {
        Section {
            if edits.conflict != nil {
                conflictRow
            }
            if previewing, preview == nil {
                ProgressView()
            } else if let preview {
                Text(PlanSeriesText.headline(preview, scope: scope))
                    .typeRole(.body)
                ForEach(preview.conflicts) { conflict in
                    Label(PlanSeriesText.conflict(conflict), systemImage: "exclamationmark.triangle")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.danger)
                }
                if !preview.conflicts.isEmpty, edits.conflict == nil {
                    reloadRow
                }
                ForEach(preview.entries.filter(\.moves)) { entry in
                    Label(PlanSeriesText.moved(entry), systemImage: "arrow.left.arrow.right")
                        .typeRole(.subhead)
                }
                ForEach(preview.entries.filter { $0.action == "skip" }) { entry in
                    Label(PlanSeriesText.skipped(entry), systemImage: "forward")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                ForEach(preview.entries.filter { $0.action == "keep" && $0.reason != "unchanged" }) { entry in
                    Label(PlanSeriesText.kept(entry), systemImage: entry.reason == "today" ? "calendar" : "lock")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                ForEach(preview.creates) { create in
                    Label(PlanSeriesText.created(create), systemImage: "plus.circle")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.kraftInk)
                }
                if scope == .week, !candidates.isEmpty {
                    ForEach(candidates) { candidate in
                        Toggle(isOn: skipBinding(candidate.id)) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(candidate.day.name(.abbreviated)) · \(candidate.title)")
                                    .typeRole(.subhead)
                                Text("Auslassen")
                                    .typeRole(.caption)
                                    .foregroundStyle(Color.inkTertiary)
                            }
                        }
                    }
                }
            } else if !valid {
                Text("Wähle zuerst gültige Tage.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            } else if edits.conflict == nil {
                Text("Vorschau wird geladen …")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkTertiary)
            }
        } header: {
            Text("Vorschau")
        } footer: {
            Text("\(sourceTitle) · Nichts wird vor dem Anwenden geändert.")
        }
        .listRowBackground(Color.surface)
    }

    private var conflictRow: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(edits.conflict?.message ?? "")
                .typeRole(.subhead)
                .foregroundStyle(Color.danger)
            Button("Neu laden", systemImage: "arrow.clockwise") {
                Task { await loadPreview(debounced: false) }
            }
            .typeRole(.footnote)
        }
    }

    private var reloadRow: some View {
        Button("Neu laden", systemImage: "arrow.clockwise") {
            Task { await loadPreview(debounced: false) }
        }
        .typeRole(.footnote)
    }

    private func loadPreview(debounced: Bool) async {
        guard valid else {
            preview = nil
            return
        }
        previewing = true
        defer { previewing = false }
        if debounced {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
        }
        edits.clearError()
        preview = await edits.preview(
            source: source,
            change: changeNow,
            weekStart: weekStart,
            skipPlanIDs: scope == .week ? skipped.sorted() : [])
        if let preview { noteCandidates(preview) }
    }

    /// Offers the open units of the week once, so the toggles stay after a skip leaves the preview.
    private func noteCandidates(_ preview: PlanSeriesPreview) {
        guard scope == .week else { return }
        for entry in preview.entries where entry.reason != "today" && entry.reason != "past" {
            guard !candidates.contains(where: { $0.id == entry.planID }) else { continue }
            candidates.append(SkipCandidate(id: entry.planID, title: entry.title, day: entry.fromOn))
        }
    }

    private func skipBinding(_ planID: String) -> Binding<Bool> {
        Binding {
            skipped.contains(planID)
        } set: { on in
            if on { skipped.insert(planID) } else { skipped.remove(planID) }
        }
    }

    private func apply() {
        guard let preview, preview.conflicts.isEmpty else { return }
        applying = true
        Task {
            defer { applying = false }
            let applied = await edits.apply(
                source: source,
                change: changeNow,
                revision: preview.revision,
                weekStart: weekStart,
                skipPlanIDs: scope == .week ? skipped.sorted() : [])
            guard applied != nil else {
                await loadPreview(debounced: false)
                return
            }
            onApplied()
            dismiss()
        }
    }
}

/// One "Trainingstage" opener: which series, its current days, and what the sheet edits.
struct PlanSeriesRequest: Identifiable {
    let id = UUID()
    let source: PlanSeriesSource
    let title: String
    let change: PlanSeriesChange
    let currentWeekdays: [Weekday]
    let sessionsPerWeek: Int?
}

/// Restarts the preview task only when the days or the scope change.
private struct PreviewKey: Hashable {
    let days: [Weekday]
    let scope: PlanSeriesScope
    let skipped: [String]
}

/// One unit of the week that may be left out of a week-only change.
private struct SkipCandidate: Identifiable, Equatable {
    let id: String
    let title: String
    let day: CalendarDate
}
