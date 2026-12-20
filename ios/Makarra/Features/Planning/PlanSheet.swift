import SwiftUI

/// "Training planen": pick a source, edit the exercises, choose when, save. Opened prefilled for
/// a template from the Routinen section.
struct PlanSheet: View {
    let planning: PlanningModel
    /// Starts the workout of a plan saved for today.
    let startNow: (Plan) -> Void
    @State private var draft: PlanDraft?
    @State private var choosingSource = false
    @State private var startable: Plan?
    @Environment(\.dismiss) private var dismiss

    init(planning: PlanningModel, prefill: PlanDraft? = nil, startNow: @escaping (Plan) -> Void) {
        self.planning = planning
        self.startNow = startNow
        _draft = State(initialValue: prefill)
    }

    var body: some View {
        NavigationStack {
            Group {
                if let binding = Binding($draft) {
                    PlanEditor(
                        planning: planning, draft: binding, save: save,
                        heading: binding.wrappedValue.timing == .weekly && binding.wrappedValue.origin == .fresh
                            ? String(localized: "Routine anlegen") : nil,
                        chooseSource: { choosingSource = true }
                    )
                } else {
                    PlanSourceList(planning: planning, choose: { draft = $0 }, startReady: startReady)
                }
            }
            .background(Color.paper)
            // The empty-day shortcut starts in the editor. Today's ready workouts and templates
            // must still be reachable without a second planning action on the Plan tab.
            .navigationDestination(isPresented: $choosingSource) {
                PlanSourceList(planning: planning, choose: { source in
                    var selected = source
                    selected.timing = .date
                    selected.date = draft?.date
                    draft = selected
                    choosingSource = false
                }, startReady: startReady)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
            .logErrorAlert(planning.error) { planning.clearError() }
            .alert("Plan für heute gespeichert", item: $startable) { plan in
                Button("Jetzt starten") {
                    startNow(plan)
                    dismiss()
                }
                Button("Später", role: .cancel) { dismiss() }
            }
        }
    }

    private func startReady(_ workout: ReadyWorkout) {
        Task {
            if let plan = await planning.plan(workout) { startable = plan }
        }
    }

    private func save() {
        guard let current = draft else { return }
        Task {
            switch await planning.save(current) {
            case .plan(let plan, isToday: true): startable = plan
            case .plan, .routine: dismiss()
            case nil: break
            }
        }
    }
}

/// Step 1: where the exercises come from.
private struct PlanSourceList: View {
    let planning: PlanningModel
    let choose: (PlanDraft) -> Void
    let startReady: (ReadyWorkout) -> Void
    @AppStorage(EquipmentPreference.key) private var equipmentRaw = EquipmentPreference.unsetRaw

    var body: some View {
        List {
            if let last = planning.lastWorkout {
                Section {
                    Button { choose(.repeating(last)) } label: {
                        SourceRow(title: String(localized: "Letztes Training wiederholen"), detail: LogFormat.strength(last))
                    }
                }
                .listRowBackground(Color.surface)
            }
            if !planning.templates.isEmpty {
                Section("Meine Vorlagen") {
                    ForEach(planning.templates) { template in
                        Button { choose(.from(template)) } label: {
                            SourceRow(title: template.title, detail: template.exercises.map(\.displayName).joined(separator: " · "))
                        }
                    }
                }
                .listRowBackground(Color.surface)
            }
            if planning.showsStarters {
                Section {
                    ForEach(Starter.all) { starter in
                        Button { choose(.from(starter)) } label: {
                            SourceRow(title: starter.title, detail: starter.entries.map(\.name).joined(separator: " · "))
                        }
                    }
                } header: {
                    Text("Vorschläge")
                } footer: {
                    Text("Wird als Vorlage gespeichert, sobald du ihn planst.")
                }
                .listRowBackground(Color.surface)
            }
            ReadyWorkoutSections(
                workouts: planning.readyWorkouts,
                equipment: EquipmentPreference.choice(raw: equipmentRaw),
                busy: planning.saving,
                start: startReady
            )
            Section {
                Button { choose(.empty()) } label: {
                    SourceRow(title: String(localized: "Leer"), detail: String(localized: "Übungen selbst auswählen"))
                }
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .overlay {
            if !planning.loaded, planning.error == nil { ProgressView() }
        }
        .navigationTitle("Training planen")
        .task { if !planning.loaded { await planning.load() } }
    }
}

private struct SourceRow: View {
    let title: String
    let detail: String

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(title)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
            Text(detail)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
                .lineLimit(2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect)
    }
}
