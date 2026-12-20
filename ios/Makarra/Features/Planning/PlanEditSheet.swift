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

/// "Bearbeiten" before the start: the existing plan editor on this unit's exercises, with the
/// choice to save just it, this week, or every matching unit of the series.
struct PlanEditSheet: View {
    let plan: Plan
    let planning: PlanningModel
    let edits: PlanEditsModel
    let today: CalendarDate
    let onSaved: () -> Void
    let onReload: () -> Void

    @State private var draft: PlanDraft
    @State private var askingScope = false
    @State private var series: SeriesRequest?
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

    private enum SeriesRequest: String, Identifiable {
        case week
        case permanent

        var id: String { rawValue }

        var scope: PlanSeriesScope { self == .week ? .week : .permanent }
    }

    private var source: PlanSeriesSource? { plan.seriesSource }

    var body: some View {
        NavigationStack {
            PlanEditor(planning: planning, draft: $draft, save: { askingScope = true }, showsTiming: false, heading: String(localized: "Einheit bearbeiten"))
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                    }
                }
        }
        .confirmationDialog("Speichern für", isPresented: $askingScope, titleVisibility: .visible) {
            Button("Nur diese Einheit") { saveUnit() }
            if source != nil {
                Button("Nur diese Woche") { series = .week }
                Button("Dauerhaft") { series = .permanent }
            }
        } message: {
            Text("Diese Woche ändert nur die kommenden Einheiten. Dauerhaft ändert die Serie.")
        }
        .sheet(item: $series) { request in
            if let source {
                PlanSeriesSheet(
                    edits: edits,
                    source: source,
                    sourceTitle: plan.title,
                    today: today,
                    change: .exercises(planID: plan.id, exercises: draft.items.map(\.body)),
                    currentWeekdays: [],
                    initialScope: request.scope,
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

    private var conflictBinding: Binding<Bool> {
        Binding {
            edits.conflict != nil
        } set: { shown in
            if !shown { edits.clearError() }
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
