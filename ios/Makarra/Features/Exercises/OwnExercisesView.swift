import SwiftUI

/// Einstellungen → Eigene Übungen: active and archived own exercises, create, edit, archive (ADR-013).
struct OwnExercisesView: View {
    let app: LoginState
    @State private var editing: EditTarget?

    private enum EditTarget: Identifiable {
        case new
        case existing(ExerciseSummary)

        var id: String {
            switch self {
            case .new: "new"
            case .existing(let exercise): exercise.id
            }
        }
    }

    private var catalog: ExerciseCatalogStore { app.exerciseCatalog }

    var body: some View {
        content
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(String(localized: "Eigene Übungen"))
            .toolbar {
                ToolbarItem(placement: .primaryAction) {
                    Button(String(localized: "Eigene Übung anlegen"), systemImage: "plus") { editing = .new }
                }
            }
            .task { await catalog.load(using: app) }
            .refreshable { await catalog.reload(using: app) }
            .sheet(item: $editing) { target in
                switch target {
                case .new: OwnExerciseEditor(app: app, mode: .create(name: ""))
                case .existing(let exercise): OwnExerciseEditor(app: app, mode: .edit(exercise))
                }
            }
    }

    @ViewBuilder
    private var content: some View {
        switch catalog.phase {
        case .loading:
            List {
                ForEach(0..<4, id: \.self) { _ in
                    OwnExerciseRow(name: "Brustpresse Studio", caption: "Brust · Maschine").loadingPlaceholder()
                }
            }
        case .failed(let error):
            ContentUnavailableView {
                Label(String(localized: "Nicht geladen"), systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button(String(localized: "Erneut")) { Task { await catalog.reload(using: app) } }
                    .buttonStyle(.glass)
            }
        case .loaded where catalog.own.isEmpty && catalog.archived.isEmpty:
            ContentUnavailableView {
                Label(String(localized: "Noch keine eigenen Übungen"), systemImage: "dumbbell")
            } description: {
                Text(String(localized: "Fehlt dir eine Übung im Katalog, leg sie in der Übungssuche oder hier an."))
            } actions: {
                Button(String(localized: "Eigene Übung anlegen")) { editing = .new }
                    .buttonStyle(.glass)
            }
        case .loaded:
            List {
                section(String(localized: "Aktiv"), catalog.own)
                section(String(localized: "Archiviert"), catalog.archived)
            }
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ exercises: [ExerciseSummary]) -> some View {
        if !exercises.isEmpty {
            Section(title) {
                ForEach(exercises) { exercise in
                    Button { editing = .existing(exercise) } label: {
                        OwnExerciseRow(name: exercise.displayName, caption: ExerciseCaption.text(exercise))
                    }
                    .buttonStyle(.plain)
                    .swipeActions { archiveButton(exercise) }
                    .accessibilityActions { archiveButton(exercise) }
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    private func archiveButton(_ exercise: ExerciseSummary) -> some View {
        Button(
            exercise.isArchived ? String(localized: "Wiederherstellen") : String(localized: "Archivieren"),
            systemImage: exercise.isArchived ? "arrow.uturn.backward" : "archivebox"
        ) {
            Task { _ = try? await catalog.update(id: exercise.id, .archived(!exercise.isArchived), using: app) }
        }
    }
}

private struct OwnExerciseRow: View {
    let name: String
    let caption: String
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(name)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
            Text(caption)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
                .lineLimit(typeSize.isAccessibilitySize ? nil : 1)
        }
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}
