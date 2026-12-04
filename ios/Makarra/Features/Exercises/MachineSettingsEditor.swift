import SwiftUI

/// The sheet for an exercise's machine settings (#94): up to five rows of name and value, suggested
/// names as chips, saved on "Fertig".
struct MachineSettingsEditor: View {
    let app: LoginState
    let exerciseID: String
    let name: String
    @State private var draft: MachineSettingsDraft
    @State private var saving = false
    @State private var failure: String?
    @FocusState private var focused: Field?
    @Environment(\.dismiss) private var dismiss

    private enum Field: Hashable {
        case label(UUID)
        case value(UUID)
    }

    init(app: LoginState, exerciseID: String, name: String) {
        self.app = app
        self.exerciseID = exerciseID
        self.name = name
        let stored = app.machineSettings.settings(for: exerciseID)
        var draft = MachineSettingsDraft(stored)
        if stored.isEmpty { draft.add() }
        _draft = State(initialValue: draft)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(draft.rows) { row in
                        rowFields(row)
                    }
                    .onDelete { draft.remove(atOffsets: $0) }
                    if draft.canAdd {
                        Button("Einstellung hinzufügen", systemImage: "plus") { focusNew(draft.add()) }
                    }
                } footer: {
                    Text(footer)
                        .typeRole(.caption)
                        .foregroundStyle(draft.problem == nil ? Color.inkTertiary : Color.danger)
                }
                .listRowBackground(Color.surface)
                if !draft.suggestions.isEmpty {
                    Section("Vorschläge") {
                        SuggestionChips(labels: draft.suggestions) { label in
                            focusNew(draft.add(label: label), value: true)
                        }
                    }
                    .listRowBackground(Color.surface)
                }
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Einstellungen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) { Task { await save() } }
                        .disabled(!draft.canSave || saving)
                }
            }
        }
    }

    private var footer: String {
        switch draft.problem {
        case .incomplete: String(localized: "Jede Einstellung braucht Name und Wert.")
        case .duplicateLabel: String(localized: "Jeder Name nur einmal.")
        case nil: String(localized: "Für \(name), bis zu \(MachineSettingsDraft.maxRows) Einstellungen.")
        }
    }

    @ViewBuilder
    private func rowFields(_ row: MachineSettingsDraft.Row) -> some View {
        HStack(spacing: Theme.Space.cardGap) {
            TextField("Name", text: Binding(get: { row.label }, set: { draft.setLabel($0, id: row.id) }), prompt: Text("Sitz"))
                .focused($focused, equals: .label(row.id))
                .textInputAutocapitalization(.sentences)
                .submitLabel(.next)
                .onSubmit { focused = .value(row.id) }
                .accessibilityLabel("Name der Einstellung")
            TextField("Wert", text: Binding(get: { row.value }, set: { draft.setValue($0, id: row.id) }), prompt: Text("4"))
                .focused($focused, equals: .value(row.id))
                .multilineTextAlignment(.trailing)
                .accessibilityLabel(row.label.isEmpty ? String(localized: "Wert") : String(localized: "Wert für \(row.label)"))
        }
        .accessibilityElement(children: .contain)
        .accessibilityAction(named: "Löschen") { draft.remove(id: row.id) }
    }

    private func focusNew(_ id: UUID?, value: Bool = false) {
        guard let id else { return }
        focused = value ? .value(id) : .label(id)
    }

    private func save() async {
        saving = true
        defer { saving = false }
        do {
            try await app.machineSettings.save(draft.settings, exerciseID: exerciseID, using: app)
            dismiss()
        } catch {
            failure = error.userMessage
        }
    }
}

/// Suggested names; a tap adds a row with that name. Wraps onto more lines at large type sizes.
private struct SuggestionChips: View {
    let labels: [String]
    let choose: (String) -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Theme.Space.row) { chips }
            VStack(alignment: .leading, spacing: Theme.Space.row) { chips }
        }
    }

    private var chips: some View {
        ForEach(labels, id: \.self) { label in
            Button(label) { choose(label) }
                .buttonStyle(.bordered)
                .tint(Color.inkSecondary)
                .accessibilityLabel("\(label) hinzufügen")
        }
    }
}
