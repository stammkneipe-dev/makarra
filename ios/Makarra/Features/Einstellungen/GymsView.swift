import SwiftUI

struct GymsView: View {
    let app: LoginState
    @State private var editor: GymEditor?
    @State private var deleting: Gym?
    @State private var deletingInProgress = false
    @State private var error: String?

    private var store: GymStore { app.gymStore }

    var body: some View {
        List {
            if let active = store.active {
                activeStudio(active)
            } else if !store.gyms.isEmpty {
                Section {
                    Label("Keine Präferenz", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(Color.kraftInk)
                        .font(.headline)
                } footer: {
                    Text("Nichts wird bevorzugt; alle Übungen bleiben sichtbar.")
                }
                .listRowBackground(Color.surface)
            }
            if case .failed(let reason) = store.phase {
                Section {
                    Text(reason.userMessage)
                    Button("Erneut versuchen") { Task { await store.load(using: app) } }
                }
            } else if case .loaded = store.phase {
                otherStudios
            }
        }
        .disabled(store.switching || deletingInProgress)
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Studio")
        .navigationBarTitleDisplayMode(.inline)
        .task { await store.load(using: app) }
        .refreshable { _ = await store.reload(using: app) }
        .overlay {
            if case .loading = store.phase { ProgressView() }
        }
        .sheet(item: $editor) { editor in
            GymStudioEditor(app: app, gym: editor.gym, page: editor.page)
        }
        .confirmationDialog("Studio löschen?", item: $deleting, titleVisibility: .visible) { gym in
            Button("Löschen", role: .destructive) {
                deletingInProgress = true
                Task {
                    defer { deletingInProgress = false }
                    error = await store.delete(id: gym.id, using: app)?.userMessage
                }
            }
        } message: { gym in
            Text("„\(gym.name)“ und seine Ausstattung werden gelöscht. Deine Übungen bleiben erhalten.")
        }
        .alert("Fehler", item: $error) { _ in
            Button("OK", role: .cancel) {}
        } message: { message in
            Text(message)
        }
    }

    private func activeStudio(_ gym: Gym) -> some View {
        Section {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Label("Aktives Studio", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.kraftInk)
                    Text(gym.name)
                        .font(.title.bold())
                        .foregroundStyle(Color.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                actions(gym)
            }
            .padding(.vertical, Theme.Space.row)
            .listRowBackground(Color.kraftSoft)
            ForEach(GymPage.shortcuts) { page in
                Button { editor = GymEditor(gym: gym, page: page) } label: {
                    GymShortcut(page: page, detail: page.summary(gym)) {
                        Image(systemName: "chevron.forward")
                            .font(.footnote.weight(.semibold))
                            .foregroundStyle(Color.inkTertiary)
                            .accessibilityHidden(true)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("gym.\(page.rawValue)")
            }
        } footer: {
            Text("Das aktive Gym bevorzugt seine Geräte in der Übungsauswahl und bei Tauschvorschlägen.")
                .font(.footnote)
                .foregroundStyle(Color.inkSecondary)
        }
        .listRowBackground(Color.surface)
    }

    private var otherStudios: some View {
        let others = store.gyms.filter { !$0.active }
        return Section {
            if store.gyms.isEmpty {
                Text("Noch kein Gym gespeichert.")
                    .foregroundStyle(Color.inkSecondary)
            }
            ForEach(others) { gym in
                HStack(spacing: Theme.Space.row) {
                    Button { switchTo(gym) } label: {
                        VStack(alignment: .leading, spacing: Theme.Space.unit) {
                            Text(gym.name).font(.headline).foregroundStyle(Color.ink)
                            Text(GymPage.equipment.summary(gym))
                                .font(.subheadline)
                                .foregroundStyle(Color.inkSecondary)
                            Label("Aktivieren", systemImage: "arrow.triangle.2.circlepath")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(Color.kraftInk)
                        }
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .padding(.vertical, Theme.Space.unit)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("gym.activate.\(gym.id)")
                    actions(gym)
                }
                .swipeActions(allowsFullSwipe: false) {
                    Button("Löschen", systemImage: "trash", role: .destructive) { deleting = gym }
                    Button("Bearbeiten", systemImage: "pencil") { editor = GymEditor(gym: gym, page: .overview) }
                        .tint(Color.kraftInk)
                }
            }
            if store.active != nil {
                Button { switchTo(nil) } label: {
                    Label("Keine Präferenz", systemImage: "circle.dashed")
                        .font(.body)
                        .foregroundStyle(Color.kraftInk)
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("gym.preference.none")
            }
            Button { editor = GymEditor(gym: nil, page: .overview) } label: {
                Label("Studio hinzufügen", systemImage: "plus")
                    .font(.body)
                    .foregroundStyle(Color.kraftInk)
                    .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("gym.add")
        } header: {
            if store.active != nil {
                Text("Studio wechseln").font(.headline).foregroundStyle(Color.inkSecondary)
            }
        }
        .listRowBackground(Color.surface)
    }

    private func actions(_ gym: Gym) -> some View {
        Menu {
            Button("Umbenennen", systemImage: "pencil") { editor = GymEditor(gym: gym, page: .rename) }
            Button("Bearbeiten", systemImage: "slider.horizontal.3") { editor = GymEditor(gym: gym, page: .overview) }
            Button("Löschen", systemImage: "trash", role: .destructive) { deleting = gym }
        } label: {
            Image(systemName: "ellipsis.circle")
                .font(.title2)
                .foregroundStyle(Color.ink)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
        }
        .buttonStyle(.borderless)
        .accessibilityLabel("Optionen für \(gym.name)")
        .accessibilityIdentifier("gym.menu.\(gym.id)")
    }

    private func switchTo(_ gym: Gym?) {
        Task {
            let result: GymStore.PreferenceResult
            if let gym {
                result = await store.activate(id: gym.id, using: app)
            } else {
                result = await store.clearActive(using: app)
            }
            error = GymPreferenceNotice(result)?.message
        }
    }
}

private struct GymEditor: Identifiable {
    let id = UUID()
    let gym: Gym?
    let page: GymPage
}