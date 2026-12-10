import SwiftUI

/// One Trainingsplan: description, key facts, each workout with its exercises and rules, and
/// "Plan starten".
struct ProgramDetailView: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let program: Program
    @State private var starting = false
    @State private var howTo: ExerciseRef?

    var body: some View {
        List {
            Section {
                if let description = program.shownDescription {
                    Text(description)
                        .typeRole(.body)
                }
                LabeledContent("Umfang", value: ProgramFormat.frequency(sessionsPerWeek: program.sessionsPerWeek, weeks: program.weeks))
                LabeledContent("Einheiten", value: "\(program.sessionsTotal)")
                if let experience = ProgramFormat.experience(program.experience) {
                    LabeledContent("Erfahrung", value: experience)
                }
                LabeledContent("Geräte", value: ProgramFormat.equipment(program.equipment))
                if let week = program.deloadWeek {
                    LabeledContent("Leichtere Woche", value: ProgramFormat.deloadWeek(week, percent: program.deloadLoadPercent))
                }
            } footer: {
                if program.equipment == .dumbbells {
                    Text("Gewichte gelten pro Kurzhantel.")
                }
            }
            .listRowBackground(Color.surface)
            ForEach(program.workouts) { workout in
                Section(workout.shownTitle) {
                    ForEach(workout.exercises) { exercise in
                        ProgramExerciseRow(exercise: exercise) { howTo = $0 }
                    }
                }
                .listRowBackground(Color.surface)
            }
            Section {
                Button { starting = true } label: {
                    Label("Plan starten", systemImage: "calendar.badge.checkmark")
                        .foregroundStyle(.white)
                }
                .labelStyle(.titleAndIcon)
                .buttonSizing(.flexible)
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .tint(Color.kraftFill)
            }
            .listRowBackground(Color.clear)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle(program.shownTitle)
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $starting) {
            ProgramStartSheet(programs: programs, planning: planning, draft: ProgramStartDraft(program: program, weeklyTarget: programs.weeklyTarget))
        }
        .sheet(item: $howTo) { ref in
            ExerciseDetailSheet(app: programs.app, ref: ref)
        }
    }
}

/// Name, sets, rule, and the how-to button; stacked at accessibility sizes.
private struct ProgramExerciseRow: View {
    let exercise: ProgramExercise
    let open: (ExerciseRef) -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(exercise.displayName)
                    .typeRole(.body)
                let layout = dynamicTypeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                    : AnyLayout(HStackLayout(spacing: Theme.Space.row))
                layout {
                    Text(ProgramFormat.sets(exercise))
                        .monospacedDigit()
                    Label(ProgramFormat.rule(exercise.progression),
                          systemImage: ProgramFormat.rises(exercise.progression) ? "arrow.up.right" : "equal")
                }
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                if exercise.main {
                    Text("Hauptübung")
                        .typeRole(.caption)
                        .foregroundStyle(Color.kraftInk)
                }
            }
            Spacer(minLength: 0)
            ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.displayName, open: open)
        }
        .padding(.vertical, Theme.Space.unit)
    }
}
