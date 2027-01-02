import SwiftUI

/// The sets of a strength workout, or the numbers of a ride or swim. Strength workouts switch into an edit
/// mode where every change is saved at once; any workout can be deleted from the menu.
struct WorkoutDetail: View {
    @State private var editor: WorkoutEditor
    @State private var editing = false
    @State private var loadingPlan = true
    @State private var showsSaved = false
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
            Section {
                WorkoutHeading(workout: editor.workout)
                if editing {
                    WorkoutMetaSection(editor: editor)
                } else if let notes = editor.notes, !notes.isEmpty {
                    Text(notes).font(.body).foregroundStyle(Color.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .listRowBackground(Color.surface)
            switch editor.workout {
            case .strength(let strength):
                strengthSections(strength)
            case .bike(let ride):
                RideSection(ride: ride)
            case .swim(let swim):
                SwimSection(swim: swim)
            }
        }
        .contentMargins(.top, Theme.Space.cardGap, for: .scrollContent)
        .listSectionSpacing(Theme.Space.cardGap)
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Color.paper)
        .navigationTitle("Training")
        .navigationSubtitle(subtitle)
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
        .onChange(of: editor.saving) { _, saving in
            showsSaved = !saving && editor.changed && editor.error == nil
        }
        .task {
            await editor.loadPlan()
            loadingPlan = false
        }
    }

    @ViewBuilder
    private func strengthSections(_ strength: StrengthWorkout) -> some View {
        let rows = editor.detailEntries
        if rows.isEmpty && !editing {
            if loadingPlan {
                ProgressView().frame(maxWidth: .infinity).listRowBackground(Color.clear)
            } else {
                ContentUnavailableView("Keine Übungen", systemImage: "dumbbell")
                    .listRowBackground(Color.clear)
            }
        }
        ForEach(rows) { row in
            switch row {
            case .done(let exercise):
                if editing {
                    EditableExerciseSection(editor: editor, exercise: exercise)
                } else {
                    ExerciseSection(editor: editor, exercise: exercise)
                }
            case .notDone(let planned):
                NotDoneSection(planned: planned, editing: editing, disabled: editor.saving) {
                    Task { await editor.addPlanned(planned) }
                }
            }
        }
        if editing {
            Section {
                Button { picking = true } label: {
                    Label("Übung hinzufügen", systemImage: "plus").font(.headline)
                }
                if strength.exercises.count > 1 {
                    Button { ordering = true } label: {
                        Label("Reihenfolge", systemImage: "arrow.up.arrow.down")
                    }
                }
            }
            .disabled(editor.saving)
            .listRowBackground(Color.surface)
        }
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
                if editor.saving {
                    ProgressView().accessibilityLabel("Speichern")
                } else if editing {
                    Button("Fertig", role: .confirm) { editing = false }
                        .tint(Color.kraftFill)
                } else {
                    Button("Bearbeiten") { editing = true }
                        .buttonStyle(.borderedProminent)
                        .tint(Color.kraftFill)
                }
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
            .disabled(editor.saving)
            .accessibilityIdentifier("workout.more")
        }
    }

    private var subtitle: String {
        if showsSaved { return String(localized: "Gespeichert") }
        guard let edited = editor.editedAt else { return "" }
        return String(localized: "bearbeitet am \(edited.formatted(date: .numeric, time: .omitted))")
    }

    private func delete() async {
        guard await editor.delete() else { return }
        dismiss()
    }
}
