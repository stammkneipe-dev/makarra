import SwiftUI

/// "Plan starten": days, growing weights, start weights, routines on the same days, weekly target.
struct ProgramStartSheet: View {
    let programs: ProgramModel
    let planning: PlanningModel
    @State var draft: ProgramStartDraft
    /// Called after a successful start, for example to leave the completion card.
    var started: () -> Void = {}
    @State private var confirmingReplace = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                ProgramDaysRows(fixed: $draft.fixedDays, days: $draft.weekdays, sessionsPerWeek: draft.sessionsPerWeek)
                routineSection
                Section {
                    Toggle("Gewichte mitwachsen lassen", isOn: $draft.progressive)
                } footer: {
                    Text("Nach jeder Einheit steigt das Gewicht, wenn alle Sätze sitzen.")
                }
                .listRowBackground(Color.surface)
                if !draft.weights.isEmpty {
                    Section {
                        ForEach($draft.weights) { $row in
                            StartWeightRow(row: $row)
                        }
                    } header: {
                        Text("Startgewichte")
                    } footer: {
                        Text(draft.perDumbbell
                            ? String(localized: "Pro Kurzhantel. Leer heißt: ergibt sich aus der ersten Einheit.")
                            : String(localized: "Leer heißt: ergibt sich aus der ersten Einheit."))
                    }
                    .listRowBackground(Color.surface)
                }
                if let target = programs.weeklyTarget, target != draft.sessionsPerWeek {
                    Section {
                        Toggle(String(localized: "Wochenziel auf \(draft.sessionsPerWeek) setzen"), isOn: $draft.setsWeeklyTarget)
                    } footer: {
                        Text("Dein Wochenziel ist \(target). Der Wochenring passt dann zum Plan.")
                    }
                    .listRowBackground(Color.surface)
                }
            }
            .scrollContentBackground(.hidden)
            .scrollDismissesKeyboard(.interactively)
            .background(Color.paper)
            .navigationTitle(draft.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Starten", systemImage: "checkmark", role: .confirm) { save(replace: false) }
                        .disabled(!draft.canSave || programs.busy)
                }
            }
            .confirmationDialog("Laufenden Plan beenden?", isPresented: $confirmingReplace, titleVisibility: .visible) {
                Button("Beenden und starten", role: .destructive) { save(replace: true) }
            } message: {
                Text("Offene Trainings des laufenden Plans werden gelöscht. Erledigte bleiben.")
            }
            .logErrorAlert(programs.error) { programs.clearError() }
            .task { await fillSuggestions() }
        }
    }

    /// "Deine Routine ‚Beine' plant auch montags." with the pause switch, off by default.
    @ViewBuilder
    private var routineSection: some View {
        let overlaps = draft.overlapping(planning.routines)
        if !overlaps.isEmpty {
            Section {
                ForEach(overlaps, id: \.routine.id) { overlap in
                    Text("Deine Routine „\(overlap.routine.title)“ plant auch \(ProgramFormat.adverbial(overlap.days)).")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                Toggle("Routinen pausieren", isOn: $draft.pausesRoutines)
            } footer: {
                Text("Sonst stehen an diesen Tagen zwei Pläne.")
            }
            .listRowBackground(Color.surface)
        }
    }

    private func fillSuggestions() async {
        let found = await programs.suggestions(for: draft.weights.map(\.exerciseID))
        for index in draft.weights.indices {
            draft.weights[index].suggestionKg = found[draft.weights[index].exerciseID]
        }
    }

    private func save(replace: Bool) {
        let current = draft
        Task {
            switch await programs.start(current, replace: replace, routines: planning.routines, planning: planning) {
            case .started:
                started()
                dismiss()
            case .needsReplace:
                confirmingReplace = true
            case .failed:
                break
            }
        }
    }
}

private struct StartWeightRow: View {
    @Binding var row: ProgramStartDraft.WeightRow

    var body: some View {
        // Name above the field, so long exercise names wrap instead of truncating.
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            label
            HStack(spacing: Theme.Space.unit) {
                TextField(row.suggestionKg.map { ProgramFormat.kg($0) } ?? String(localized: "leer"), text: $row.text)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .foregroundStyle(WeightInput.parse(row.text) == .invalid ? Color.danger : Color.ink)
                    .accessibilityLabel(String(localized: "Startgewicht \(row.name) in Kilogramm"))
                Text("kg")
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
        }
    }

    private var label: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(row.name)
                if let suggestion = row.suggestionKg {
                    Button("Zuletzt \(ProgramFormat.kg(suggestion))") {
                        row.text = WeightInput.text(for: suggestion, locale: ProgramFormat.locale)
                    }
                    .typeRole(.caption)
                    .buttonStyle(.borderless)
                    .accessibilityHint("Übernimmt das Gewicht")
                }
        }
    }
}
