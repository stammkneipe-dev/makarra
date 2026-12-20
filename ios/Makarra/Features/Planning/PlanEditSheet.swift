import SwiftUI

extension Plan {
    /// The series a permanent change would touch, from the origin the contract adds; older data
    /// falls back to the program run or the routine request id.
    var seriesSource: PlanSeriesSource? {
        switch origin {
        case .program(let runID, _, _, _): return .program(programRunID: runID)
        case .routine(let templateID, _, _, _): return .routine(templateID: templateID)
        case .manual, .unknown, nil: break
        }
        if let runID = programRunID { return .program(programRunID: runID) }
        if let requestID = clientRequestID, requestID.hasPrefix("routine:") {
            let parts = requestID.split(separator: ":")
            if parts.count >= 2 { return .routine(templateID: String(parts[1])) }
        }
        return nil
    }

    /// A unit that may still be moved, edited or deleted: open and not started anywhere.
    var isEditable: Bool { status == .planned && startedAt == nil }
}

/// "Bearbeiten" before the start: the existing plan editor on this unit's exercises. The bottom
/// bar says what a save reaches: this unit, this Berlin week, or every matching unit of the series.
struct PlanEditSheet: View {
    /// Where the edited exercises go.
    enum SaveScope: String, CaseIterable, Identifiable {
        case unit
        case week
        case permanent

        var id: String { rawValue }

        var title: String {
            switch self {
            case .unit: String(localized: "Nur diese Einheit")
            case .week: String(localized: "Nur diese Woche")
            case .permanent: String(localized: "Dauerhaft")
            }
        }

        var detail: String {
            switch self {
            case .unit: String(localized: "Ändert nur diesen Termin.")
            case .week: String(localized: "Ändert nur die Einheiten dieser Woche.")
            case .permanent: String(localized: "Ändert die Serie und passende künftige Einheiten.")
            }
        }
    }

    let plan: Plan
    let planning: PlanningModel
    let edits: PlanEditsModel
    let today: CalendarDate
    let onSaved: () -> Void
    let onReload: () -> Void

    @State private var draft: PlanDraft
    @State private var saveScope: SaveScope = .unit
    @State private var series: SaveScope?
    @Environment(\.dismiss) private var dismiss

    init(
        plan: Plan,
        planning: PlanningModel,
        edits: PlanEditsModel,
        today: CalendarDate,
        onSaved: @escaping () -> Void,
        onReload: @escaping () -> Void
    ) {
        self.plan = plan
        self.planning = planning
        self.edits = edits
        self.today = today
        self.onSaved = onSaved
        self.onReload = onReload
        _draft = State(initialValue: PlanDraft.from(plan))
    }

    private var source: PlanSeriesSource? { plan.seriesSource }

    /// The week a week-scoped save would touch, and whether this unit is in it.
    private var weekRange: String { PlanWeek.containing(today).rangeLabel() }
    private var inCurrentWeek: Bool { plan.plannedOn.isoWeekStart == today.isoWeekStart }

    /// Never offers a scope the server or the week cannot take. A non-series unit saves directly.
    private var scopes: [SaveScope] {
        var scopes: [SaveScope] = [.unit]
        if source != nil {
            if edits.canChangeWeekOnly, inCurrentWeek { scopes.append(.week) }
            scopes.append(.permanent)
        }
        return scopes
    }

    private var scopeLabel: String {
        saveScope == .week
            ? "\(saveScope.title) · \(weekRange)"
            : saveScope.title
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                PlanEditor(
                    planning: planning,
                    draft: $draft,
                    save: save,
                    showsTiming: false,
                    heading: String(localized: "Einheit bearbeiten")
                )
                if scopes.count > 1 { scopeBar }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
        }
        .sheet(item: $series) { scope in
            if let source {
                PlanSeriesSheet(
                    edits: edits,
                    source: source,
                    sourceTitle: plan.title,
                    today: today,
                    change: .exercises(planID: plan.id, exercises: draft.items.map(\.body)),
                    currentWeekdays: [],
                    initialScope: scope == .week ? .week : .permanent,
                    onApplied: {
                        onSaved()
                        dismiss()
                    }
                )
            }
        }
        .alert("Nicht gespeichert", isPresented: conflictBinding) {
            if edits.conflict?.needsReload == true {
                Button("Neu laden") {
                    dismiss()
                    onReload()
                }
            }
            Button("OK", role: .cancel) { edits.clearError() }
        } message: {
            Text(edits.conflict?.message ?? "")
        }
        .logErrorAlert(edits.conflict == nil ? edits.error : nil) { edits.clearError() }
    }

    /// Always visible above the home indicator: what a save reaches, with the exact week.
    private var scopeBar: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Divider()
            Menu {
                ForEach(scopes) { scope in
                    Button(scope == .week ? "\(scope.title) · \(weekRange)" : scope.title) { saveScope = scope }
                }
            } label: {
                HStack(spacing: Theme.Space.row) {
                    Image(systemName: "square.stack.3d.up")
                    Text(scopeLabel)
                    Image(systemName: "chevron.up.chevron.down")
                }
                .typeRole(.subhead)
                .foregroundStyle(Color.kraftInk)
            }
            Text(saveScope == .week ? String(localized: "Nur diese Woche: \(weekRange).") : saveScope.detail)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Theme.Space.cardPad)
        .padding(.vertical, Theme.Space.row)
        .background(Color.paper)
    }

    private var conflictBinding: Binding<Bool> {
        Binding {
            edits.conflict != nil
        } set: { shown in
            if !shown { edits.clearError() }
        }
    }

    private func save() {
        guard scopes.contains(saveScope) else { return }
        switch saveScope {
        case .unit: saveUnit()
        case .week, .permanent: series = saveScope
        }
    }

    private func saveUnit() {
        Task {
            guard await edits.saveExercises(plan: plan, draft: draft) != nil else { return }
            onSaved()
            dismiss()
        }
    }
}
