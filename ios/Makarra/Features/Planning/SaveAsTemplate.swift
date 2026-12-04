import SwiftUI

/// One "Als Vorlage speichern" for a logged strength workout, with the name the prompt starts on.
struct TemplateSaveRequest: Identifiable, Equatable {
    let sessionID: String
    let suggestedTitle: String

    var id: String { sessionID }
}

/// Asks for a name, then posts `POST /api/sessions/:id/template`. Shown while `request` is set.
private struct SaveAsTemplatePrompt: ViewModifier {
    let app: LoginState
    @Binding var request: TemplateSaveRequest?
    /// Runs after a save, so a list of templates on screen picks the new one up.
    let saved: () async -> Void
    @State private var title = ""
    @State private var outcome: Outcome?

    enum Outcome: Identifiable {
        case saved(String)
        case failed(APIError)

        var id: String {
            switch self {
            case .saved(let title): "saved-" + title
            case .failed(let error): "failed-" + error.userMessage
            }
        }
    }

    func body(content: Content) -> some View {
        content
            .alert("Als Vorlage speichern", item: $request) { pending in
                TextField("Name", text: $title)
                Button("Sichern") { Task { await save(pending) } }
                    .disabled(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                Button("Abbrechen", role: .cancel) {}
            } message: { _ in
                Text("Übungen, Sätze und Intervalle werden mit Wiederholungen, Gewichten und Dauer übernommen.")
            }
            .onChange(of: request) { _, next in if let next { title = next.suggestedTitle } }
            .alert(outcome.map(Self.title) ?? "", item: $outcome) { _ in
                Button("OK", role: .cancel) {}
            } message: { outcome in
                switch outcome {
                case .saved(let title): Text("„\(title)“ steht jetzt unter Vorlagen im Kraft-Tab.")
                case .failed(let error): Text(error.userMessage)
                }
            }
    }

    private static func title(_ outcome: Outcome) -> String {
        if case .failed = outcome { return String(localized: "Nicht gespeichert") }
        return String(localized: "Vorlage gespeichert")
    }

    private func save(_ pending: TemplateSaveRequest) async {
        do {
            let template = try await SessionTemplate.save(app: app, sessionID: pending.sessionID, title: title)
            outcome = .saved(template.title)
            await saved()
        } catch {
            outcome = .failed(error)
        }
    }
}

extension View {
    func saveAsTemplatePrompt(
        app: LoginState,
        request: Binding<TemplateSaveRequest?>,
        saved: @escaping () async -> Void = {}
    ) -> some View {
        modifier(SaveAsTemplatePrompt(app: app, request: request, saved: saved))
    }
}
