import SwiftUI

/// Archive, restore, and delete in the editor of an own exercise. A used exercise cannot be deleted; the
/// alert offers archiving, which keeps history and personal bests (ADR-013).
struct OwnExerciseActions: View {
    let app: LoginState
    let exercise: ExerciseSummary
    let done: () -> Void
    @State private var confirmingDelete = false
    @State private var inUse = false
    @State private var failure: String?

    var body: some View {
        Section {
            Button(
                exercise.isArchived ? String(localized: "Wiederherstellen") : String(localized: "Archivieren"),
                systemImage: exercise.isArchived ? "arrow.uturn.backward" : "archivebox"
            ) {
                Task { await setArchived(!exercise.isArchived) }
            }
            Button(String(localized: "Löschen"), systemImage: "trash", role: .destructive) { confirmingDelete = true }
                .foregroundStyle(Color.danger)
            if let failure {
                Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
            }
        }
        .listRowBackground(Color.surface)
        .confirmationDialog(String(localized: "Übung löschen?"), isPresented: $confirmingDelete, titleVisibility: .visible) {
            Button(String(localized: "Löschen"), role: .destructive) { Task { await delete() } }
        } message: {
            Text(String(localized: "Geht nur, solange sie in keinem Training, Plan, keiner Vorlage und keinem Programm vorkommt."))
        }
        .alert(String(localized: "Wird noch verwendet"), isPresented: $inUse) {
            Button(String(localized: "Archivieren")) { Task { await setArchived(true) } }
            Button(String(localized: "Abbrechen"), role: .cancel) {}
        } message: {
            Text(String(localized: "Archiviere sie stattdessen. Verlauf und Bestleistungen bleiben."))
        }
    }

    private func setArchived(_ archived: Bool) async {
        do {
            _ = try await app.exerciseCatalog.update(id: exercise.id, .archived(archived), using: app)
            done()
        } catch {
            failure = error.userMessage
        }
    }

    private func delete() async {
        do {
            try await app.exerciseCatalog.delete(id: exercise.id, using: app)
            done()
        } catch {
            if case .conflict = error { inUse = true } else { failure = error.userMessage }
        }
    }
}
