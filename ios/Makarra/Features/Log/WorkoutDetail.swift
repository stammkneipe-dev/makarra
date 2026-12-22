import SwiftUI

/// The sets of a strength workout, or the numbers of a ride or swim. Strength workouts switch into an edit
/// mode where every change is saved at once; any workout can be deleted from the menu.
struct WorkoutDetail: View {
    @State private var editor: WorkoutEditor
    @State private var editing = false
    @State private var picking = false
    @State private var ordering = false
    @State private var confirmingDelete = false
    @State private var savingTemplate: TemplateSaveRequest?
    @State private var sharing: StrengthWorkout?
    @State private var exportingToStrava = false
    @Environment(\.dismiss) private var dismiss
    /// Runs when the detail closes after a write, so the list behind it shows the new state.
    private let changed: () async -> Void

    init(workout: Workout, app: LoginState, changed: @escaping () async -> Void) {
        _editor = State(initialValue: WorkoutEditor(workout: workout, app: app))
        self.changed = changed
    }

    var body: some View {
        List {
            switch editor.workout {
            case .strength(let strength):
                if editing {
                    WorkoutMetaSection(editor: editor)
                } else if let notes = strength.notes {
                    Section { Text(notes).typeRole(.body) }.listRowBackground(Color.surface)
                }
                ForEach(editor.detailEntries) { row in
                    switch row {
                    case .done(let exercise):
                        if editing {
                            EditableExerciseSection(editor: editor, exercise: exercise)
                        } else {
                            ExerciseSection(exercise: exercise)
                        }
                    case .notDone(let planned):
                        NotDoneSection(planned: planned, editing: editing, disabled: editor.saving) {
                            Task { await editor.addPlanned(planned) }
                        }
                    }
                }
                if editing {
                    Section {
                        Button { picking = true } label: { Label("Übung hinzufügen", systemImage: "plus") }
                        if strength.exercises.count > 1 {
                            Button { ordering = true } label: { Label("Reihenfolge", systemImage: "arrow.up.arrow.down") }
                        }
                    }
                    .listRowBackground(Color.surface)
                }
            case .bike(let ride):
                RideSection(ride: ride)
            case .swim(let swim):
                SwimSection(swim: swim)
            }
        }
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Color.paper)
        .navigationTitle(editor.workout.performedOn.name())
        .navigationSubtitle(editedLine)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { toolbar }
        .sheet(isPresented: $picking) {
            ExercisePicker(app: editor.app) { exercise in Task { await editor.addExercise(exercise) } }
        }
        .sheet(isPresented: $ordering) {
            ExerciseOrderList(rows: orderRows, disabled: editor.saving) { source, destination in
                Task { await editor.moveEntries(from: source, to: destination) }
            } move: { row, move in
                guard let entry = entries.first(where: { $0.id == row.id }) else { return }
                Task { await editor.move(entry, move) }
            }
        }
        .confirmationDialog("Training löschen?", isPresented: $confirmingDelete, titleVisibility: .visible) {
            Button("Löschen", role: .destructive) { Task { await delete() } }
        } message: {
            Text("Alle Übungen und Sätze dieses Trainings werden gelöscht.")
        }
        .logErrorAlert(editor.error) { editor.clearError() }
        .saveAsTemplatePrompt(app: editor.app, request: $savingTemplate)
        .fullScreenCover(item: $sharing) { workout in
            WorkoutShareEditor(workout: workout, durationSeconds: nil, app: editor.app)
        }
        .sheet(isPresented: $exportingToStrava) {
            StravaExportView(workout: editor.workout, app: editor.app)
        }
        .onDisappear {
            if editor.changed { Task { await changed() } }
        }
        .task { await editor.loadPlan() }
    }

    private var entries: [WorkoutExercise] {
        if case .strength(let session) = editor.workout { session.exercises } else { [] }
    }

    /// The rows of "Reihenfolge", from what the server stored after the last write.
    private var orderRows: [ExerciseOrderList.Row] {
        entries.map { entry in
            ExerciseOrderList.Row(
                id: entry.id, name: entry.displayName, letter: editor.letter(of: entry),
                moves: ExerciseOrder.Move.allCases.filter { editor.canMove(entry, $0) }
            )
        }
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        if case .strength = editor.workout {
            ToolbarItem(placement: .topBarTrailing) {
                Button(editing ? "Fertig" : "Bearbeiten") { editing.toggle() }
                    .bold(editing)
            }
        }
        ToolbarItem(placement: .topBarTrailing) {
            Menu {
                if case .strength(let strength) = editor.workout {
                    Button("Foto teilen", systemImage: "camera") { sharing = strength }
                    Button("Als Vorlage speichern", systemImage: "square.and.arrow.down") {
                        savingTemplate = TemplateSaveRequest(sessionID: editor.workout.id, suggestedTitle: editor.notes ?? "")
                    }
                }
                Button("Zu Strava exportieren", systemImage: "arrow.up.right.square") {
                    exportingToStrava = true
                }
                .accessibilityIdentifier("strava.export.open")
                Button("Löschen", systemImage: "trash", role: .destructive) { confirmingDelete = true }
            } label: {
                Label("Mehr", systemImage: "ellipsis")
            }
            .accessibilityIdentifier("workout.more")
        }
    }

    private var editedLine: String {
        guard let edited = editor.editedAt else { return "" }
        return String(localized: "bearbeitet am \(edited.formatted(date: .numeric, time: .omitted))")
    }

    private func delete() async {
        guard await editor.delete() else { return }
        dismiss()
    }
}

/// Label and value side by side; stacked at accessibility sizes, where a long value would wrap
/// beside the label (#238).
private struct ExerciseSection: View {
    let exercise: WorkoutExercise
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Section(exercise.displayName) {
            ForEach(exercise.allSets) { set in
                let layout = dynamicTypeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                    : AnyLayout(HStackLayout())
                layout {
                    Text(exercise.label(of: set)).typeRole(.caption).foregroundStyle(Color.inkTertiary)
                    if !dynamicTypeSize.isAccessibilitySize { Spacer() }
                    VStack(alignment: .trailing, spacing: 2) {
                        Text(LogFormat.set(set, timed: exercise.isTimed)).typeRole(.body).monospacedDigit()
                        if let effort = LogFormat.effort(set) {
                            Text(effort).typeRole(.caption).foregroundStyle(Color.inkTertiary)
                        }
                    }
                }
            }
        }
        .listRowBackground(Color.surface)
    }
}

/// A plan exercise the workout has no entry for (#228): muted, no sets. In edit mode it can be
/// added afterwards with the planned sets.
private struct NotDoneSection: View {
    let planned: PlanExercise
    let editing: Bool
    let disabled: Bool
    let add: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Section {
            // Stacked at accessibility sizes: beside "nicht gemacht" the name broke mid-word (#238).
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                : AnyLayout(HStackLayout())
            layout {
                Text(planned.displayName).typeRole(.body).foregroundStyle(Color.inkSecondary)
                if !dynamicTypeSize.isAccessibilitySize { Spacer() }
                Text("nicht gemacht").typeRole(.caption).foregroundStyle(Color.inkTertiary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            if editing {
                Button(action: add) { Label("Nachtragen", systemImage: "plus") }
                    .disabled(disabled)
                    .accessibilityHint(Text("Fügt \(planned.displayName) mit den geplanten Sätzen hinzu"))
            }
        }
        .listRowBackground(Color.surface)
    }
}

private struct RideSection: View {
    let ride: BikeWorkout

    var body: some View {
        Section {
            LabeledContent("Dauer", value: "\(ride.durationMin) min")
            if let km = ride.distanceKm { LabeledContent("Strecke", value: LogFormat.kg(km).replacingOccurrences(of: " kg", with: " km")) }
            if let kcal = ride.kcal { LabeledContent("Energie", value: "\(kcal) kcal") }
            if let notes = ride.notes { Text(notes) }
        }
        .listRowBackground(Color.surface)
    }
}

private struct SwimSection: View {
    let swim: SwimWorkout

    var body: some View {
        Section {
            LabeledContent("Dauer", value: "\(swim.durationMin) min")
            if let meters = swim.distanceM { LabeledContent("Strecke", value: meters.formatted() + " m") }
            if let pace = LogFormat.pace(durationMin: swim.durationMin, distanceM: swim.distanceM) {
                LabeledContent("Pace", value: pace + " /100 m")
            }
            LabeledContent("Becken", value: swim.poolLengthM.map { String(localized: "\($0) m") } ?? String(localized: "Freiwasser"))
            if let laps = swim.laps { LabeledContent("Bahnen", value: "\(laps)") }
            if let kcal = swim.kcal { LabeledContent("Energie", value: "\(kcal) kcal") }
            if let notes = swim.notes { Text(notes) }
        }
        .listRowBackground(Color.surface)
    }
}
