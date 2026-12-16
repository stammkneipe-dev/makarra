import SwiftUI

/// Creates or edits one own exercise (ADR-013). From the picker, `choose` receives the saved exercise, or the
/// existing one a 409 names, and adds it to the workout or plan.
struct OwnExerciseEditor: View {
    enum Mode {
        case create(name: String)
        case edit(ExerciseSummary)
    }

    let app: LoginState
    let mode: Mode
    var choose: ((ExerciseSummary) -> Void)?
    @State private var draft: OwnExerciseDraft
    @State private var saving = false
    @State private var saved = false
    @State private var failure: String?
    @State private var issues: [String: String] = [:]
    @State private var existing: ExerciseSummary?
    @Environment(\.dismiss) private var dismiss

    init(app: LoginState, mode: Mode, choose: ((ExerciseSummary) -> Void)? = nil) {
        self.app = app
        self.mode = mode
        self.choose = choose
        switch mode {
        case .create(let name): _draft = State(initialValue: OwnExerciseDraft(name: name))
        case .edit(let exercise): _draft = State(initialValue: OwnExerciseDraft(exercise))
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                fields
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
                if let existing { existingSection(existing) }
                if case .edit(let exercise) = mode {
                    OwnExerciseActions(app: app, exercise: exercise) { dismiss() }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(isNew ? String(localized: "Eigene Übung") : draft.trimmedName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm) { Task { await save() } }
                        .disabled(!draft.canSave || saving)
                }
            }
            .sensoryFeedback(.success, trigger: saved)
        }
    }

    private var isNew: Bool {
        if case .create = mode { true } else { false }
    }

    @ViewBuilder
    private var fields: some View {
        Section {
            TextField(String(localized: "Name"), text: $draft.name)
                .textInputAutocapitalization(.sentences)
            issue("name")
            if case .edit(let exercise) = mode {
                LabeledContent(String(localized: "Art"), value: exercise.kind == .cardio ? String(localized: "Ausdauer") : String(localized: "Kraft"))
            } else {
                Picker(String(localized: "Art"), selection: $draft.kind) {
                    Text(String(localized: "Kraft")).tag(OwnExerciseDraft.Kind.strength)
                    Text(String(localized: "Ausdauer")).tag(OwnExerciseDraft.Kind.cardio)
                }
                .pickerStyle(.segmented)
            }
        }
        .listRowBackground(Color.surface)
        Section {
            if draft.kind == .strength {
                musclePicker
                Picker(String(localized: "Zählt"), selection: $draft.measure) {
                    Text(String(localized: "Wiederholungen")).tag(ExerciseMeasure.reps)
                    Text(String(localized: "Zeit")).tag(ExerciseMeasure.time)
                }
                .pickerStyle(.segmented)
                issue("measure")
            }
            Picker(String(localized: "Gerät"), selection: $draft.equipment) {
                Text(String(localized: "Keins")).tag(ExerciseEquipment?.none)
                ForEach(ExerciseEquipment.allCases, id: \.self) { equipment in
                    Text(equipment.label).tag(Optional(equipment))
                }
            }
            .pickerStyle(.menu)
            TextField(String(localized: "Notiz"), text: $draft.notes, axis: .vertical)
            issue("notes")
        } footer: {
            Text(String(localized: "Zeit für Halteübungen wie Wandsitzen. Zum Beispiel Sitzhöhe oder Stufe als Notiz."))
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private var musclePicker: some View {
        Picker(String(localized: "Muskel"), selection: $draft.muscle) {
            Text(String(localized: "Bitte wählen")).tag(Muscle?.none)
            ForEach(Muscle.allCases, id: \.self) { muscle in
                Text(muscle.label).tag(Optional(muscle))
            }
        }
        .pickerStyle(.menu)
        if case .edit(let exercise) = mode, exercise.primaryMuscle == nil {
            Text(String(localized: "Bisher: \(MuscleGroupLabel.german(exercise.muscleGroup))"))
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        issue("muscles")
        issue("muscle_group")
    }

    @ViewBuilder
    private func existingSection(_ exercise: ExerciseSummary) -> some View {
        Section {
            if exercise.isOwn {
                Button(exercise.isArchived ? String(localized: "Wiederherstellen und nehmen") : String(localized: "Diese nehmen")) {
                    Task { await take(exercise) }
                }
            } else {
                Button(String(localized: "Katalogübung nehmen")) { Task { await take(exercise) } }
            }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private func issue(_ path: String) -> some View {
        if let message = issues.first(where: { $0.key.hasPrefix(path) })?.value {
            Text(message).typeRole(.footnote).foregroundStyle(Color.danger)
        }
    }

    private func save() async {
        saving = true
        defer { saving = false }
        failure = nil
        issues = [:]
        existing = nil
        switch mode {
        case .create: await create()
        case .edit(let exercise): await update(exercise)
        }
    }

    private func create() async {
        switch await app.exerciseCatalog.create(draft, using: app) {
        case .created(let exercise): finish(exercise)
        case .catalog(let exercise):
            failure = String(localized: "„\(exercise.displayName)“ steht schon im Katalog.")
            existing = exercise
        case .own(let exercise):
            failure = String(localized: "Du hast schon eine eigene Übung mit diesem Namen.")
            existing = exercise
        case .failed(let error): show(error)
        }
    }

    private func update(_ exercise: ExerciseSummary) async {
        do {
            finish(try await app.exerciseCatalog.update(id: exercise.id, .details(draft), using: app))
        } catch {
            if case .conflict(_, _) = error, draft.measure != exercise.measure {
                failure = String(localized: "Die Übung ist schon im Einsatz; Wiederholungen oder Zeit lassen sich nicht mehr ändern.")
            } else if case .conflict = error {
                failure = String(localized: "Eine Übung mit diesem Namen gibt es schon.")
            } else {
                show(error)
            }
        }
    }

    /// Takes the exercise a 409 named; an archived own one is restored first.
    private func take(_ exercise: ExerciseSummary) async {
        guard exercise.isArchived else { return finish(exercise) }
        do {
            finish(try await app.exerciseCatalog.update(id: exercise.id, .archived(false), using: app))
        } catch {
            show(error)
        }
    }

    private func finish(_ exercise: ExerciseSummary) {
        saved.toggle()
        dismiss()
        choose?(exercise)
    }

    private func show(_ error: APIError) {
        if case .validation(_, let found) = error, !found.isEmpty {
            issues = Dictionary(found.map { ($0.path, $0.message) }, uniquingKeysWith: { first, _ in first })
        } else {
            failure = error.userMessage
        }
    }
}
