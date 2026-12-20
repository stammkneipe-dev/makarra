import SwiftUI

struct CoachCard: Decodable, Sendable {
    enum Kind: String, Decodable, Sendable {
        case start, ready, schedule, edit, days, targets, progression, swap, note, end, delete
    }
    let kind: Kind
    let summary: String
    let token: String
    let destructive: Bool

    func decision(accept: Bool) throws -> Endpoint<CoachReceipt> {
        Endpoint(.post, ["api", "coach", accept ? "confirm" : "dismiss"],
                 body: try JSONEncoder().encode(["token": token]))
    }

    var title: LocalizedStringKey {
        switch kind {
        case .start: destructive ? "Laufenden Plan beenden und wechseln" : "Diesen Plan starten"
        case .ready, .schedule: "Training einplanen"
        case .edit: "Plan bearbeiten"
        case .days: "Trainingstage ändern (1 = Mo)"
        case .targets: "Sätze und Wiederholungen ändern"
        case .progression: "Progression ändern"
        case .swap: "Übung wechseln und Gewicht zurücksetzen"
        case .note: "Notiz hinzufügen"
        case .end: "Programm beenden"
        case .delete: "Plan löschen"
        }
    }
}

struct CoachReceipt: Decodable, Sendable { let ok: Bool }
struct CoachReply: Decodable, Sendable {
    let text: String
    let card: CoachCard?
}
private struct CoachProvider: Decodable, Sendable {
    let id, name, region: String
    let privacy: URL
    let zdr: Bool
}
private struct CoachStatus: Decodable, Sendable {
    let available, consent: Bool
    let provider: CoachProvider?
}
private struct CoachMessage: Encodable {
    struct Context: Encodable {
        let frequency: Int
        let equipment: String
        let target: Int
    }
    let id = UUID()
    let message: String
    let onboarding: Context?
}
private struct CoachHistory: Decodable, Sendable {
    struct Turn: Decodable, Sendable { let message, reply: String }
    let turns: [Turn]
}
private struct CoachLine: Identifiable {
    let id = UUID()
    let body: String
    let mine: Bool
}

struct AICoach: View {
    let app: LoginState
    var answers: ProgramAnswers?
    var preferences = ""
    var finished: (() async -> Void)?

    static func available(in app: LoginState) async -> Bool {
        let status: CoachStatus? = try? await app.send(Endpoint(.get, ["api", "coach", "status"]))
        return status?.available == true && status?.provider != nil
    }
    private enum Phase { case loading, offline, consent(CoachProvider), chat }
    @State private var phase = Phase.loading
    @State private var lines: [CoachLine] = []
    @State private var pending: CoachCard?
    @State private var draft = ""
    @State private var busy = false
    @State private var proposed = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                switch phase {
                case .loading: ProgressView()
                case .offline: offline
                case .consent(let provider): consent(provider)
                case .chat: chat
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.paper)
            .navigationTitle("KI-Coach")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Schließen") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        Button("Chat löschen", role: .destructive) { perform { try await remove("history") } }
                        Button("Einwilligung widerrufen", role: .destructive) { perform { try await remove("consent") } }
                    } label: { Image(systemName: "ellipsis.circle") }
                    .disabled(busy)
                }
            }
        }
        .tint(Color.kraftInk)
        .task {
            perform { try await load() }
        }
    }

    private var offline: some View {
        ContentUnavailableView {
            Label("KI-Coach ist offline", systemImage: "wifi.slash")
        } actions: {
            if let url = app.server.pageURL(.mcpSetup) {
                Link("Eigenen Coach über MCP verbinden", destination: url)
                    .buttonStyle(.borderedProminent).tint(Color.kraftFill)
            }
            Button("Erneut versuchen") { perform { try await load() } }.disabled(busy)
        }
    }

    private func consent(_ provider: CoachProvider) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Image(systemName: "hand.raised.fill").font(.largeTitle).foregroundStyle(Color.kraftInk)
                Link("\(provider.name) · \(provider.region)", destination: provider.privacy).font(.headline)
                Text("Ich willige ausdrücklich ein, dass meine Nachrichten, Trainings- und Körperdaten (Gesundheitsdaten) an die externe KI in den USA gesendet werden. Makarra speichert den Chat 30 Tage. Widerruf im Chat löscht den Verlauf.")
                if provider.zdr { Text("Keine Speicherung beim Anbieter, kein Modelltraining.") }
                if let url = URL(string: "https://privacy.stammkneipe.dev/makarra/") {
                    Link("Datenschutz", destination: url)
                }
                Button("Einwilligen und fortfahren") {
                    perform {
                        let data = try JSONEncoder().encode(["provider": provider.id])
                        let _: CoachReceipt = try await app.send(Endpoint(.put, ["api", "coach", "consent"], body: data))
                        try await load()
                    }
                }.buttonStyle(.borderedProminent).tint(Color.kraftFill).disabled(busy)
            }.padding()
        }
    }

    private var chat: some View {
        VStack {
            ScrollView {
                VStack(spacing: 16) {
                    ForEach(lines) { line in
                        Text(verbatim: line.body)
                            .padding(14)
                            .background(line.mine ? Color.kraftFill.opacity(0.16) : Color.secondary.opacity(0.1),
                                        in: RoundedRectangle(cornerRadius: 16))
                            .frame(maxWidth: .infinity, alignment: line.mine ? .trailing : .leading)
                    }
                    if let pending { confirmation(pending) }
                    if busy { ProgressView() }
                }.padding()
            }.defaultScrollAnchor(.bottom)
            if pending == nil && draft.isEmpty && !busy {
                ViewThatFits(in: .horizontal) {
                    HStack { planActions }
                    VStack { planActions }
                }.buttonStyle(.bordered).tint(Color.kraftFill)
                Button("Wann ist mein nächstes Training?") {
                    draft = String(localized: "Wann ist mein nächstes Training?")
                }.buttonStyle(.bordered).tint(Color.kraftFill)
            }
            HStack {
                TextField("Frage zum Training", text: $draft, axis: .vertical)
                    .lineLimit(1...4).textFieldStyle(.roundedBorder)
                Button {
                    let message = draft
                    perform { try await send(message, answers: nil) }
                } label: { Label("Senden", systemImage: "arrow.up.circle.fill").labelStyle(.iconOnly).font(.title) }
                    .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || draft.utf16.count > 1000)
            }.disabled(busy || pending != nil).padding()
        }
    }

    @ViewBuilder private var planActions: some View {
        Button("Training planen") { draft = String(localized: "Schlag mir einen Trainingsplan vor.") + " " }
        Button("Plan bearbeiten") { draft = String(localized: "Plan bearbeiten") + ": " }
    }

    private func confirmation(_ card: CoachCard) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            ForEach(Array(card.summary.components(separatedBy: "\n\n").enumerated()), id: \.offset) { _, section in
                Text(verbatim: section).font(.body).fixedSize(horizontal: false, vertical: true)
            }
            Button(card.title, role: card.destructive ? .destructive : nil) { decide(card, accept: true) }
                .buttonStyle(.borderedProminent).tint(card.destructive ? Color.red : Color.kraftFill)
            Button("Verwerfen") { decide(card, accept: false) }
        }.padding().frame(maxWidth: .infinity, alignment: .leading)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16)).disabled(busy)
    }

    private func perform(_ action: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                try await action()
            } catch {
                pending = nil
                phase = .offline
            }
        }
    }

    private func load() async throws {
        let status: CoachStatus = try await app.send(Endpoint(.get, ["api", "coach", "status"]))
        guard status.available, let provider = status.provider else { phase = .offline; return }
        guard status.consent else { phase = .consent(provider); return }
        let history: CoachHistory = try await app.send(Endpoint(.get, ["api", "coach", "history"]))
        lines = history.turns.flatMap { [CoachLine(body: $0.message, mine: true), CoachLine(body: $0.reply, mine: false)] }
        phase = .chat
        if let answers, !proposed {
            let request = [String(localized: "Schlag mir einen Trainingsplan vor."),
                           answers.experience.label, preferences.trimmingCharacters(in: .whitespacesAndNewlines)]
                .filter { !$0.isEmpty }.joined(separator: "\n")
            try await send(request, answers: answers)
            proposed = true
        }
    }

    private func send(_ text: String, answers: ProgramAnswers?) async throws {
        let context = answers.map { CoachMessage.Context(frequency: $0.frequency.rawValue,
            equipment: $0.equipment.label, target: $0.frequency.weeklyTarget) }
        let body = try JSONEncoder().encode(CoachMessage(message: text, onboarding: context))
        let reply: CoachReply = try await app.send(Endpoint(.post, ["api", "coach", "messages"], body: body))
        draft = ""
        lines.append(CoachLine(body: text, mine: true))
        pending = reply.card
        if pending == nil { lines.append(CoachLine(body: reply.text, mine: false)) }
    }

    private func decide(_ card: CoachCard, accept: Bool) {
        perform {
            let receipt = try await app.send(card.decision(accept: accept))
            pending = nil
            if accept && receipt.ok {
                lines.append(CoachLine(body: String(localized: "Änderung gespeichert"), mine: false))
                if let finished, [.start, .ready, .schedule].contains(card.kind) {
                    dismiss()
                    await finished()
                }
            }
        }
    }

    private func remove(_ path: String) async throws {
        let _: CoachReceipt = try await app.send(Endpoint(.delete, ["api", "coach", path]))
        lines = []
        pending = nil
        proposed = true
        try await load()
    }

}
