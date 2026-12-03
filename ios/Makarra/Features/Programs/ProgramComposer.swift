import SwiftUI

/// The composer's state without SwiftUI: 1 to 7 own templates in order, rules from the server.
struct ProgramComposerDraft: Equatable {
    static let workoutRange = 1...7
    static let sessionsRange = 1...7
    static let weeksRange = 1...26

    var title = ""
    var sessionsPerWeek = 3
    var weeks = 8
    var hasDeload = false
    var deloadWeek = 5
    var templates: [Template] = []
    let requestID: String

    init(requestID: String = ProgramStartDraft.newRequestID()) {
        self.requestID = requestID
    }

    var trimmedTitle: String { title.trimmingCharacters(in: .whitespacesAndNewlines) }

    var canSave: Bool {
        !trimmedTitle.isEmpty && Self.workoutRange.contains(templates.count) && (!hasDeload || (1...weeks).contains(deloadWeek))
    }

    var body: NewProgramBody? {
        guard canSave else { return nil }
        return NewProgramBody(
            clientRequestID: requestID, title: trimmedTitle, sessionsPerWeek: sessionsPerWeek, weeks: weeks,
            deloadWeek: hasDeload ? deloadWeek : nil,
            workouts: templates.map { .init(title: $0.title, templateID: $0.id) })
    }
}

/// "Aus Vorlagen zusammenstellen". Rules per exercise change only via API and MCP in v1.
struct ProgramComposer: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let created: (Program) -> Void
    @State private var draft = ProgramComposerDraft()
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section("Titel") {
                    TextField("Titel", text: $draft.title)
                        .textInputAutocapitalization(.sentences)
                }
                .listRowBackground(Color.surface)
                Section {
                    Stepper(value: $draft.sessionsPerWeek, in: ProgramComposerDraft.sessionsRange) {
                        LabeledContent("Einheiten pro Woche", value: "\(draft.sessionsPerWeek)")
                    }
                    Stepper(value: $draft.weeks, in: ProgramComposerDraft.weeksRange) {
                        LabeledContent("Wochen", value: "\(draft.weeks)")
                    }
                    Toggle("Leichtere Woche", isOn: $draft.hasDeload)
                    if draft.hasDeload {
                        Stepper(value: $draft.deloadWeek, in: 1...draft.weeks) {
                            LabeledContent("In Woche", value: "\(draft.deloadWeek)")
                        }
                    }
                } footer: {
                    Text("In der leichteren Woche gelten 70 % der Gewichte.")
                }
                .listRowBackground(Color.surface)
                Section {
                    ForEach(draft.templates) { template in
                        Text(template.title)
                            .typeRole(.body)
                    }
                    .onMove { draft.templates.move(fromOffsets: $0, toOffset: $1) }
                    .onDelete { draft.templates.remove(atOffsets: $0) }
                    if draft.templates.count < ProgramComposerDraft.workoutRange.upperBound {
                        Menu {
                            ForEach(planning.templates) { template in
                                Button(template.title) { draft.templates.append(template) }
                            }
                        } label: {
                            Label("Training hinzufügen", systemImage: "plus")
                        }
                    }
                } header: {
                    Text("Trainings im Wechsel")
                } footer: {
                    Text("Die Übungen werden aus den Vorlagen kopiert. Hauptübungen steigen um 2,5 kg, Beine um 5 kg, wenn alle Sätze sitzen.")
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .environment(\.editMode, .constant(.active))
            .navigationTitle("Eigener Plan")
            .navigationBarTitleDisplayMode(.inline)
            .onChange(of: draft.weeks) { _, weeks in draft.deloadWeek = min(draft.deloadWeek, weeks) }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm, action: save)
                        .disabled(!draft.canSave || programs.busy)
                }
            }
            .logErrorAlert(programs.error) { programs.clearError() }
        }
    }

    private func save() {
        guard let body = draft.body else { return }
        Task {
            if let program = await programs.create(body) {
                dismiss()
                created(program)
            }
        }
    }
}
