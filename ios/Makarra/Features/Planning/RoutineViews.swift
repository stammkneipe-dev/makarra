import SwiftUI

/// What the Kraft tab opens the planning sheet with.
struct PlanSheetRequest: Identifiable {
    let id = UUID()
    let prefill: PlanDraft?
}

/// "Training planen" with "Ohne Plan starten" beside it, the Routinen list, and the Vorlagen
/// entry. Sits in the Kraft tab's list.
struct PlanningSections: View {
    let planning: PlanningModel
    let startFree: () -> Void
    @Binding var sheet: PlanSheetRequest?
    /// False while the empty Heute section shows the same two buttons.
    var showsActions = true
    /// False while the empty day section shows its own Training planen.
    var showsPlanAction = true
    @State private var doomed: Template?

    var body: some View {
        Section {
            if showsActions {
                PlanningActions(
                    plan: { sheet = PlanSheetRequest(prefill: nil) },
                    startFree: startFree,
                    showsPlan: showsPlanAction)
                    .padding(.vertical, Theme.Space.unit)
            }
        }
        .listRowBackground(Color.surface)
        // On the section that always exists, so a delete from Routinen can confirm.
        .templateDeletion(planning: planning, doomed: $doomed)
        if !planning.routines.isEmpty {
            Section("Routinen") {
                ForEach(planning.routines) { routine in
                    RoutineRow(template: routine) { sheet = PlanSheetRequest(prefill: .from(routine)) }
                        .swipeActions {
                            Button("Löschen", systemImage: "trash", role: .destructive) { doomed = routine }
                            Button(routine.paused ? "Fortsetzen" : "Pausieren", systemImage: routine.paused ? "play" : "pause") {
                                Task { await planning.setPaused(routine, paused: !routine.paused) }
                            }
                        }
                }
            }
            .listRowBackground(Color.surface)
        }
        if !planning.templates.isEmpty {
            Section {
                NavigationLink {
                    TemplateListView(planning: planning, sheet: $sheet, doomed: $doomed)
                } label: {
                    LabeledContent("Vorlagen", value: "\(planning.templates.count)")
                }
            }
            .listRowBackground(Color.surface)
        }
    }
}

/// "Training planen" and "Ohne Plan starten". Stacked, full width: side by side they wrap
/// mid-word at large text sizes. Own button styles, so the list row does not merge both into one
/// tap target. `todayFirst` swaps which one is prominent: with no plan for today, starting now is
/// the way in and planning the detour (#318).
struct PlanningActions: View {
    let plan: () -> Void
    let startFree: () -> Void
    var todayFirst = false
    /// False while the empty day section owns the one Training planen.
    var showsPlan = true

    var body: some View {
        VStack(spacing: Theme.Space.row) {
            if todayFirst {
                startFreeButton(prominent: true)
                if showsPlan { planButton(prominent: false) }
            } else {
                if showsPlan { planButton(prominent: true) }
                startFreeButton(prominent: !showsPlan)
            }
        }
    }

    // A list row gives a Label its icon column; the plain style keeps icon and title together
    // in the middle of the full-width button.
    @ViewBuilder
    private func planButton(prominent: Bool) -> some View {
        if prominent {
            Button(action: plan) {
                // The list row tints icons with the accent, which vanishes on the kraft fill.
                planLabel.foregroundStyle(.white)
            }
            .buttonStyle(.glassProminent)
            .tint(Color.kraftFill)
        } else {
            Button(action: plan) { planLabel }
                .buttonStyle(.glass)
                .tint(Color.kraftInk)
        }
    }

    @ViewBuilder
    private func startFreeButton(prominent: Bool) -> some View {
        if prominent {
            Button(action: startFree) {
                startFreeLabel.foregroundStyle(.white)
            }
            .buttonStyle(.glassProminent)
            .tint(Color.kraftFill)
        } else {
            Button(action: startFree) { startFreeLabel }
                .buttonStyle(.glass)
                .tint(Color.kraftInk)
        }
    }

    private var planLabel: some View {
        Label("Training planen", systemImage: "calendar.badge.plus")
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .controlSize(.large)
    }

    private var startFreeLabel: some View {
        Label("Ohne Plan starten", systemImage: "play")
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .controlSize(.large)
    }
}

private struct RoutineRow: View {
    let template: Template
    let edit: () -> Void

    var body: some View {
        Button(action: edit) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(template.title)
                    .typeRole(.body)
                    .foregroundStyle(template.paused ? Color.inkTertiary : Color.ink)
                Text(RoutineFormat.line(template))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .accessibilityHint("Routine bearbeiten")
    }
}

/// Every template and routine; tap to plan from it.
private struct TemplateListView: View {
    let planning: PlanningModel
    @Binding var sheet: PlanSheetRequest?
    @Binding var doomed: Template?

    var body: some View {
        List {
            ForEach(planning.templates) { template in
                Button { sheet = PlanSheetRequest(prefill: .from(template)) } label: {
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        Text(template.title)
                            .typeRole(.body)
                            .foregroundStyle(Color.ink)
                        Text(template.isRoutine ? RoutineFormat.line(template) : String(localized: "\(template.exercises.count) Übungen"))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(.rect)
                }
                .swipeActions {
                    Button("Löschen", systemImage: "trash", role: .destructive) { doomed = template }
                }
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Vorlagen")
        .templateDeletion(planning: planning, doomed: $doomed)
    }
}

private extension View {
    func templateDeletion(planning: PlanningModel, doomed: Binding<Template?>) -> some View {
        confirmationDialog("Vorlage löschen?", item: doomed, titleVisibility: .visible) { template in
            Button("Löschen", role: .destructive) { Task { await planning.delete(template) } }
        } message: { template in
            Text(template.isRoutine
                ? "„\(template.title)“ wird gelöscht. Schon geplante Trainings bleiben."
                : "„\(template.title)“ wird gelöscht.")
        }
    }
}
