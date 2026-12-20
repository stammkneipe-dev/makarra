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
    /// The request the shown preview answers; apply only uses a frozen, current one.
    @State private var previewKey: PreviewKey?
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
        // Never rewritten here: a week intent must not become a permanent change silently.
        _scope = State(initialValue: initialScope)
    }

    private var editsDays: Bool {
        if case .weekdays = change { return true }
        return false
    }

    private var scopes: [PlanSeriesScope] {
        edits.canChangeWeekOnly ? PlanSeriesScope.allCases : [.permanent]
    }

    private var weekRange: String { PlanWeek.containing(today).rangeLabel() }

    private var weekStart: CalendarDate? { scope.weekStart(today: today) }

    private var changeNow: PlanSeriesChange {
        switch change {
        case .weekdays: .weekdays(days.sorted())
        case .exercises(let planID, let exercises): .exercises(planID: planID, exercises: exercises)
        }
    }

    /// Seeded from the unchanged week, so a rejected reduced request still has skip candidates.
    private var seedChange: PlanSeriesChange {
        switch change {
        case .weekdays: .weekdays(currentWeekdays.sorted())
        case .exercises: change
        }
    }

    /// A permanent program keeps its sessions per week exactly. A week-only change may drop one,
    /// and the units to leave out are chosen from its answer.
    private var valid: Bool {
        guard editsDays else { return true }
        if scope == .week { return !days.isEmpty }
        if let sessionsPerWeek { return days.count == sessionsPerWeek }
        return !days.isEmpty
    }

    /// Skips reduce one week only; a permanent change never carries them.
    private var offersSkips: Bool {
        scope == .week && !candidates.isEmpty && (days.count < currentWeekdays.count || !skipped.isEmpty)
    }

    private var key: PreviewKey {
        PreviewKey(days: days.sorted(), scope: scope, skipped: skipped.sorted())
    }

    /// Apply needs a preview that answers exactly the current picks and skips.
    private var canApply: Bool {
        valid && !previewing && !applying && preview != nil && previewKey == key && preview?.conflicts.isEmpty == true
    }

    var body: some View {
        NavigationStack {
            Form {
                if scopes.contains(scope) {
                    scopeSection
                } else {
                    unavailableScopeSection
                }
                if editsDays { daysSection.disabled(applying) }
                if offersSkips { skipSection }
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
                    .disabled(!canApply)
                }
            }
            .task(id: key) { await loadPreview(debounced: true) }
            // Skips belong to one week: a new scope starts from the preview's own candidates.
            .onChange(of: scope) {
                skipped = []
                candidates = []
            }
            .logErrorAlert(edits.conflict == nil ? edits.error : nil) { edits.clearError() }
        }
        .presentationDetents([.large])
    }

    private var scopeSection: some View {
        Section {
            if scopes.count > 1 {
                Picker("Gilt für", selection: $scope) {
                    ForEach(scopes) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .disabled(applying)
            }
            if scope == .week {
                Text("Nur diese Woche: \(weekRange).")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            }
            Text(scopeHint)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        } header: {
            Text("Wirkung")
        }
        .listRowBackground(Color.surface)
    }

    /// A week that cannot be changed here stays visible as refused, with an explicit way out.
    private var unavailableScopeSection: some View {
        Section {
            Text("Nur diese Woche ist hier nicht verfügbar.")
                .typeRole(.subhead)
            Button("Dauerhaft ändern") { scope = .permanent }
        } header: {
            Text("Wirkung")
        }
        .listRowBackground(Color.surface)
    }

    private var scopeHint: String {
        switch scope {
        case .week:
            String(localized: "Nur diese Woche. Trainingsplan und Routine bleiben, wie sie sind.")
        case .permanent:
            editsDays
                ? String(localized: "Die Tage der Serie ändern sich dauerhaft.")
                : String(localized: "Die Übungen der Serie ändern sich dauerhaft.")
        }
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
                Text(days.count < sessionsPerWeek
                    ? String(localized: "Wähle \(sessionsPerWeek) Tage oder lasse Einheiten aus.")
                    : String(localized: "Wähle \(sessionsPerWeek) Tage."))
            } else if scope == .week {
                Text("Nur diese Woche werden die Einheiten auf die neuen Tage verschoben.")
            } else {
                Text("Ab morgen angleichen. Schon erzeugte, unberührte Einheiten wandern mit.")
            }
        }
        .listRowBackground(Color.surface)
    }

    /// The units to leave out of a shortened week. Above the preview, so every toggle stays reachable.
    private var skipSection: some View {
        Section {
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
                .accessibilityIdentifier("skip-\(candidate.id)")
                .disabled(applying)
            }
        } header: {
            Text("Einheiten auslassen")
        } footer: {
            Text("Ausgelassene Einheiten werden übersprungen und behalten ihren Fortschritt.")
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
                ForEach(preview.entries.filter { $0.action == "skip" }) { entry in
                    Label(PlanSeriesText.skipped(entry), systemImage: "forward")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                ForEach(preview.entries.filter(\.moves)) { entry in
                    Label(PlanSeriesText.moved(entry), systemImage: "arrow.left.arrow.right")
                        .typeRole(.subhead)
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
            } else if !valid {
                Text("Wähle zuerst gültige Tage.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            } else if let error = edits.error {
                Text(error.userMessage)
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
        guard valid, scopes.contains(scope) else {
            preview = nil
            previewKey = nil
            return
        }
        let request = key
        if previewKey != request { preview = nil }
        previewing = true
        defer { if request == key { previewing = false } }
        if debounced {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, request == key else { return }
        }
        // A reduced request may be refused before a skip is chosen; the original week still
        // offers the units to leave out.
        if scope == .week, candidates.isEmpty, days.sorted() != currentWeekdays.sorted() {
            if let seed = await edits.preview(source: source, change: seedChange, weekStart: weekStart) {
                guard !Task.isCancelled, request == key else { return }
                noteCandidates(seed)
            }
            guard !Task.isCancelled, request == key else { return }
            edits.clearError()
        }
        let answer = await edits.preview(
            source: source,
            change: changeNow,
            weekStart: weekStart,
            skipPlanIDs: scope == .week ? skipped.sorted() : [])
        // A slow answer of an older pick never overwrites the current one.
        guard !Task.isCancelled, request == key else { return }
        preview = answer
        previewKey = answer == nil ? nil : request
        if let answer { noteCandidates(answer) }
    }

    /// Only open, untouched units can be left out; started, edited, done or past ones stay locked.
    private func noteCandidates(_ preview: PlanSeriesPreview) {
        guard scope == .week else { return }
        for entry in preview.entries where entry.action == "move" || (entry.action == "keep" && entry.reason == "unchanged") {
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
        guard canApply, let preview, let request = previewKey else { return }
        // Frozen before the Task: a pick made while the request runs must not change its body.
        let change = changeNow
        let week = weekStart
        let skips = scope == .week ? skipped.sorted() : []
        applying = true
        Task {
            defer { applying = false }
            let applied = await edits.apply(
                source: source,
                change: change,
                revision: preview.revision,
                weekStart: week,
                skipPlanIDs: skips)
            guard applied != nil else {
                await loadPreview(debounced: false)
                return
            }
            // The picks changed while the request ran: the reload shows the new state instead.
            guard request == key else {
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

/// Identifies one preview request: the days, the scope, and the skipped units.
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
