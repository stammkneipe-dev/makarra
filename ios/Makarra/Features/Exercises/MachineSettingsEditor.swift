import SwiftUI

/// The sheet for an exercise's machine settings (#94): up to five rows of name and value, suggested
/// names as chips, saved on "Fertig". It edits only a list the server confirmed (#40): while the
/// load is pending or failed it shows progress or retry, never an empty editable list that a
/// save would PUT over stored seat and pad settings.
struct MachineSettingsEditor: View {
    let app: LoginState
    let exerciseID: String
    let name: String
    @State private var draft: MachineSettingsDraft?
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
    }

    private var state: MachineSettingsStore.LoadState { app.machineSettings.state(for: exerciseID) }

    var body: some View {
        NavigationStack {
            Group {
                switch state {
                case .loaded:
                    form
                case .failed(let error):
                    ContentUnavailableView {
                        Label("Nicht geladen", systemImage: "wifi.exclamationmark")
                    } description: {
                        Text(error.userMessage)
                    } actions: {
                        Button("Erneut") { Task { await load(retry: true) } }
                            .buttonStyle(.glass)
                    }
                case .idle, .loading:
                    ProgressView()
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .background(Color.paper)
            .navigationTitle("Einstellungen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) { Task { await save() } }
                        .disabled(draft == nil || !(draft?.canSave ?? false) || saving || !app.machineSettings.isLoaded(exerciseID))
                }
            }
            .task(id: exerciseID) { await load(retry: false) }
        }
    }

    private var form: some View {
        Form {
            if let current = draft {
                Section {
                    ForEach(current.rows) { row in
                        rowFields(row, draft: current)
                    }
                    .onDelete { draft?.remove(atOffsets: $0) }
                    if current.canAdd {
                        Button("Einstellung hinzufügen", systemImage: "plus") { focusNew(draft?.add()) }
                    }
                } footer: {
                    Text(footer(current))
                        .typeRole(.caption)
                        .foregroundStyle(current.problem == nil ? Color.inkTertiary : Color.danger)
                }
                .listRowBackground(Color.surface)
                if !current.suggestions.isEmpty {
                    Section("Vorschläge") {
                        SuggestionChips(labels: current.suggestions) { label in
                            focusNew(draft?.add(label: label), value: true)
                        }
                    }
                    .listRowBackground(Color.surface)
                }
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
            }
        }
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
    }

    private func load(retry: Bool) async {
        await app.machineSettings.load(exerciseID: exerciseID, using: app, retry: retry)
        guard app.machineSettings.isLoaded(exerciseID) else { return }
        guard draft == nil else { return }
        let stored = app.machineSettings.settings(for: exerciseID)
        var next = MachineSettingsDraft(stored)
        if stored.isEmpty { next.add() }
        draft = next
    }

    private func footer(_ draft: MachineSettingsDraft) -> String {
        switch draft.problem {
        case .incomplete: String(localized: "Jede Einstellung braucht Name und Wert.")
        case .duplicateLabel: String(localized: "Jeder Name nur einmal.")
        case nil: String(localized: "Für \(name), bis zu \(MachineSettingsDraft.maxRows) Einstellungen.")
        }
    }

    @ViewBuilder
    private func rowFields(_ row: MachineSettingsDraft.Row, draft: MachineSettingsDraft) -> some View {
        HStack(spacing: Theme.Space.cardGap) {
            TextField("Name", text: Binding(get: { row.label }, set: { self.draft?.setLabel($0, id: row.id) }), prompt: Text("Sitz"))
                .focused($focused, equals: .label(row.id))
                .textInputAutocapitalization(.sentences)
                .submitLabel(.next)
                .onSubmit { focused = .value(row.id) }
                .accessibilityLabel("Name der Einstellung")
            TextField("Wert", text: Binding(get: { row.value }, set: { self.draft?.setValue($0, id: row.id) }), prompt: Text("4"))
                .focused($focused, equals: .value(row.id))
                .multilineTextAlignment(.trailing)
                .accessibilityLabel(row.label.isEmpty ? String(localized: "Wert") : String(localized: "Wert für \(row.label)"))
        }
        .accessibilityElement(children: .contain)
        .accessibilityAction(named: "Löschen") { self.draft?.remove(id: row.id) }
    }

    private func focusNew(_ id: UUID?, value: Bool = false) {
        guard let id else { return }
        focused = value ? .value(id) : .label(id)
    }

    private func save() async {
        guard let draft, draft.canSave, app.machineSettings.isLoaded(exerciseID) else { return }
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
