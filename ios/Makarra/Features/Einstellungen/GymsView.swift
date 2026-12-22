import SwiftUI

/// Gym profiles (#291): the user's gyms or home locations, their equipment, and which one is active.
struct GymsView: View {
    let app: LoginState
    @State private var editor: GymEditor?
    @State private var deleting: Gym?
    @State private var actionError: APIError?
    @State private var preferenceNotice: GymPreferenceNotice?

    var body: some View {
        List {
            Section {
                if app.gymStore.gyms.isEmpty {
                    Text("Noch kein Gym gespeichert.")
                        .typeRole(.body)
                        .foregroundStyle(Color.inkSecondary)
                } else {
                    Button(action: clearPreference) { preferenceRow }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("gym.preference.none")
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
                    Label("Studio hinzufügen", systemImage: "plus")
                        .frame(minHeight: 44)
                }
                .accessibilityIdentifier("gym.add")
            } footer: {
                Text("Das aktive Gym bevorzugt seine Geräte in der Übungsauswahl und bei Tauschvorschlägen.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Studio")
        .navigationBarTitleDisplayMode(.inline)
        .task { await app.gymStore.load(using: app) }
        .refreshable { _ = await app.gymStore.reload(using: app) }
        .overlay {
            if case .loading = app.gymStore.phase {
                ProgressView()
            }
        }
        .sheet(item: $editor) { editor in
            GymStudioEditor(app: app, gym: editor.gym)
        }
        .confirmationDialog(
            "Studio löschen?",
            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible
        ) {
            Button("Löschen", role: .destructive) {
                if let gym = deleting { Task { await delete(gym) } }
            }
        } message: {
            Text("Die Übungen bleiben; nur dieses Studio und seine Geräteliste verschwinden.")
        }
        .alert("Fehler", item: $actionError) { _ in
            Button("OK", role: .cancel) {}
        } message: { error in
            Text(error.userMessage)
        }
        .alert(
            "Fehler",
            isPresented: Binding(get: { preferenceNotice != nil }, set: { if !$0 { preferenceNotice = nil } }),
            presenting: preferenceNotice
        ) { _ in
            Button("OK", role: .cancel) {}
        } message: { notice in
            Text(notice.message)
        }
    }

    /// "Keine Präferenz" clears the active gym through DELETE /api/gyms/active; gyms stay saved.
    private var preferenceRow: some View {
        HStack(spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text("Keine Präferenz")
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                Text("Nichts wird bevorzugt; alle Übungen bleiben sichtbar.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            Spacer(minLength: Theme.Space.row)
            if app.gymStore.active == nil {
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityLabel(Text("Aktiv"))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect)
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

    /// Detail labels when this app saved them; otherwise the coarse list an older response still sends.
    private func equipmentCaption(_ gym: Gym) -> String {
        if !gym.equipmentDetail.isEmpty {
            return gym.equipmentDetail.map { String(localized: $0.label) }.joined(separator: " · ")
        }
        return gym.equipment.isEmpty
            ? String(localized: "Keine Geräte gespeichert")
            : gym.equipment.map { String(localized: $0.label) }.joined(separator: " · ")
    }

    private func activate(_ gym: Gym) {
        guard !gym.active else { return }
        Task {
            let result = await app.gymStore.activate(id: gym.id, using: app)
            if let notice = GymPreferenceNotice(result) { preferenceNotice = notice }
        }
    }

    private func clearPreference() {
        guard app.gymStore.active != nil else { return }
        Task {
            let result = await app.gymStore.clearActive(using: app)
            if let notice = GymPreferenceNotice(result) { preferenceNotice = notice }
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


