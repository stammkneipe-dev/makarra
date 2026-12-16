import SwiftUI

/// Gym profiles (#291): the user's gyms or home locations, their equipment, and which one is active.
struct GymsView: View {
    let app: LoginState
    @State private var editor: GymEditor?
    @State private var deleting: Gym?
    @State private var actionError: APIError?

    var body: some View {
        List {
            Section {
                if app.gymStore.gyms.isEmpty {
                    Text("Noch kein Gym gespeichert.")
                        .typeRole(.body)
                        .foregroundStyle(Color.inkSecondary)
                }
                ForEach(app.gymStore.gyms) { gym in
                    Button { activate(gym) } label: { row(gym) }
                        .buttonStyle(.plain)
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) { deleting = gym } label: {
                                Label("Löschen", systemImage: "trash")
                            }
                            Button { editor = .existing(gym) } label: {
                                Label("Bearbeiten", systemImage: "pencil")
                            }
                            .tint(Color.kraftInk)
                        }
                }
                Button { editor = .new } label: {
                    Label("Gym hinzufügen", systemImage: "plus")
                        .frame(minHeight: 44)
                }
            } footer: {
                Text("Das aktive Gym bestimmt, welche Geräte die Übungsauswahl und die Tauschvorschläge bevorzugen. Übungen ohne passendes Gerät bleiben sichtbar, nur weiter unten.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Gyms")
        .navigationBarTitleDisplayMode(.inline)
        .task { await app.gymStore.load(using: app) }
        .refreshable { await app.gymStore.reload(using: app) }
        .overlay {
            if case .loading = app.gymStore.phase {
                ProgressView()
            }
        }
        .sheet(item: $editor) { editor in
            GymEditorSheet(app: app, gym: editor.gym)
        }
        .confirmationDialog(
            "Gym löschen?",
            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible
        ) {
            Button("Löschen", role: .destructive) {
                if let gym = deleting { Task { await delete(gym) } }
            }
        } message: {
            Text("Die Übungen bleiben; nur dieses Gym und seine Geräteliste verschwinden.")
        }
        .alert("Fehler", item: $actionError) { _ in
            Button("OK", role: .cancel) {}
        } message: { error in
            Text(error.userMessage)
        }
    }

    private func row(_ gym: Gym) -> some View {
        HStack(spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(gym.name)
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                Text(equipmentCaption(gym))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            Spacer(minLength: Theme.Space.row)
            if gym.active {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityLabel(Text("Aktiv"))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect)
    }

    /// Joined as one string, so every equipment name keeps its catalog translation.
    private func equipmentCaption(_ gym: Gym) -> String {
        gym.equipment.isEmpty
            ? String(localized: "Keine Geräte gespeichert")
            : gym.equipment.map { String(localized: $0.label) }.joined(separator: " · ")
    }

    private func activate(_ gym: Gym) {
        guard !gym.active else { return }
        Task {
            if let error = await app.gymStore.activate(id: gym.id, using: app) { actionError = error }
        }
    }

    private func delete(_ gym: Gym) async {
        if let error = await app.gymStore.delete(id: gym.id, using: app) { actionError = error }
    }
}

/// What the editor sheet is for; the id keeps one sheet per gym.
private enum GymEditor: Identifiable {
    case new
    case existing(Gym)

    var id: String {
        switch self {
        case .new: "new"
        case .existing(let gym): gym.id
        }
    }

    var gym: Gym? {
        if case .existing(let gym) = self { gym } else { nil }
    }
}

/// Name and equipment of one gym, saved through `GymStore`.
private struct GymEditorSheet: View {
    let app: LoginState
    let gym: Gym?
    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var equipment: Set<ExerciseEquipment>
    @State private var error: APIError?
    @State private var saving = false

    init(app: LoginState, gym: Gym?) {
        self.app = app
        self.gym = gym
        _name = State(initialValue: gym?.name ?? "")
        _equipment = State(initialValue: Set(gym?.equipment ?? []))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Name") {
                    TextField("Gym oder Zuhause", text: $name)
                }
                Section {
                    ForEach(ExerciseEquipment.allCases, id: \.self) { equipment in
                        Toggle(isOn: binding(equipment)) {
                            Text(equipment.label)
                        }
                    }
                } header: {
                    Text("Geräte")
                } footer: {
                    Text("Nur Geräte einschalten, die es dort gibt. Ohne Auswahl wird nichts bevorzugt.")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
                if let error {
                    Section {
                        Text(error.userMessage)
                            .foregroundStyle(Color.danger)
                    }
                }
            }
            .navigationTitle(gym == nil ? "Neues Gym" : "Gym bearbeiten")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Speichern") { save() }
                        .disabled(saving || trimmedName.isEmpty)
                }
            }
        }
    }

    private var trimmedName: String {
        name.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func binding(_ equipment: ExerciseEquipment) -> Binding<Bool> {
        Binding(
            get: { self.equipment.contains(equipment) },
            set: { on in
                if on {
                    self.equipment.insert(equipment)
                } else {
                    self.equipment.remove(equipment)
                }
            }
        )
    }

    private func save() {
        saving = true
        Task {
            let ordered = ExerciseEquipment.allCases.filter(equipment.contains)
            let result: APIError?
            if let gym {
                result = await app.gymStore.update(id: gym.id, name: name, equipment: ordered, using: app)
            } else {
                result = await app.gymStore.create(name: name, equipment: ordered, using: app)
            }
            saving = false
            if let result { error = result } else { dismiss() }
        }
    }
}
