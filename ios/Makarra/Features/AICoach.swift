import SwiftUI

struct CoachCard: Decodable, Sendable, Equatable {
    /// `tool` is any other MCP write; a kind newer than this app reads as `unknown` and still
    /// shows its summary and buttons.
    enum Kind: String, Decodable, Sendable {
        case start, ready, schedule, edit, days, targets, progression, swap, note, end, delete, tool, unknown

        init(from decoder: any Decoder) throws {
            self = Kind(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .unknown
        }
    }
    let kind: Kind
    let summary: String
    let token: String
    let destructive: Bool
    /// The server's action label, in the user's language, for `tool` cards.
    var label: String? = nil

    private enum CodingKeys: String, CodingKey {
        case kind, summary, token, destructive
        case label = "title"
    }

    func decision(accept: Bool) throws -> Endpoint<CoachReceipt> {
        Endpoint(.post, ["api", "coach", accept ? "confirm" : "dismiss"],
                 body: try JSONEncoder().encode(["token": token]))
    }

    /// The server's label when it sent one, else the app's label for the kind.
    var title: Text {
        if let label, !label.isEmpty { return Text(verbatim: label) }
        return Text(kindTitle)
    }

    private var kindTitle: LocalizedStringKey {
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
        case .tool, .unknown: "Bestätigen"
        }
    }
}

struct CoachReceipt: Decodable, Sendable { let ok: Bool }
struct CoachReply: Decodable, Sendable, Equatable {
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
    let kickoff: String?
}
struct CoachHistory: Decodable, Sendable {
    struct Turn: Decodable, Sendable { let message, reply: String }
    let turns: [Turn]
}

struct AICoach: View {
    /// The tab keeps the chat as its root without a close action; a sheet keeps its close.
    enum Presentation: Equatable { case modal, tab }

    let app: LoginState
    var answers: ProgramAnswers?
    var preferences = ""
    /// The onboarding kickoff: after consent, ask the model to open the chat instead of sending a prompt.
    var kickoff = false
    var finished: (() async -> Void)?
    var presentation: Presentation = .modal
    /// The tab shows the same profile access as the other main pages. A modal keeps its close.
    var profile: ProfileModel?
    var openProfile: (() -> Void)?
    #if DEBUG
    var demo: CoachDemoScene?
    #endif

    static func available(in app: LoginState) async -> Bool {
        let status: CoachStatus? = try? await app.send(Endpoint(.get, ["api", "coach", "status"]))
        return status?.available == true && status?.provider != nil
    }
    private enum Phase { case loading, offline, consent(CoachProvider), chat }
    @State private var phase = Phase.loading
    @State private var conversation = CoachConversation()
    @State private var busy = false
    @State private var proposed = false
    @State private var decisionError: String?
    /// The first status/history load runs once. Switching tabs must not reload the history over a
    /// draft, a running answer or an open card.
    @State private var loaded = false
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
            .navigationTitle(presentation == .tab ? "Coach" : "KI-Coach")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if presentation == .modal {
                    ToolbarItem(placement: .cancellationAction) { Button("Schließen") { dismiss() } }
                }
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        Button("Chat löschen", role: .destructive) { perform { try await remove("history") } }
                        Button("Einwilligung widerrufen", role: .destructive) { perform { try await remove("consent") } }
                    } label: { Label("Mehr", systemImage: "ellipsis.circle") }
                    .disabled(busy || conversation.replying)
                }
                if presentation == .tab, let profile, let openProfile {
                    ToolbarItem(placement: .topBarTrailing) {
                        ProfileButton(initials: profile.initials, open: openProfile)
                    }
                }
            }
        }
        .tint(Color.kraftInk)
        .task {
            guard !loaded else { return }
            loaded = true
            #if DEBUG
            if let demo {
                conversation = demo.conversation
                phase = .chat
                return
            }
            #endif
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
        CoachChat(conversation: $conversation, busy: busy, decisionError: decisionError,
                  send: submit, retry: retry, decide: decide)
    }

    private func perform(_ action: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                try await action()
            } catch {
                phase = .offline
            }
        }
    }

    private func load() async throws {
        let status: CoachStatus = try await app.send(Endpoint(.get, ["api", "coach", "status"]))
        guard status.available, let provider = status.provider else { phase = .offline; return }
        guard status.consent else { phase = .consent(provider); return }
        let history: CoachHistory = try await app.send(Endpoint(.get, ["api", "coach", "history"]))
        conversation.load(history)
        decisionError = nil
        phase = .chat
        if kickoff, !proposed, conversation.turns.isEmpty {
            proposed = true
            run(conversation.start("", kickoff: true))
        } else if let answers, !proposed {
            let request = [String(localized: "Schlag mir einen Trainingsplan vor."),
                           answers.experience.label, preferences.trimmingCharacters(in: .whitespacesAndNewlines)]
                .filter { !$0.isEmpty }.joined(separator: "\n")
            proposed = true
            run(conversation.start(request, answers: answers))
        }
    }

    private func submit() {
        guard !busy, let next = conversation.submit() else { return }
        run(next)
    }

    /// Sends the failed message again under a new id; its bubble stays where it is.
    private func retry() {
        guard !busy, let next = conversation.retry() else { return }
        run(next)
    }

    private func run(_ next: CoachTurn) {
        Task { await exchange(next) }
    }

    /// Finish on the terminal event, even if the connection stays open.
    private func exchange(_ turn: CoachTurn) async {
        let context = turn.answers.map { CoachMessage.Context(frequency: $0.frequency.rawValue,
            equipment: $0.equipment.label, target: $0.frequency.weeklyTarget) }
        let kickoff = turn.kickoff ? "onboarding" : nil
        do {
            let body = try JSONEncoder().encode(CoachMessage(message: turn.message, onboarding: context, kickoff: kickoff))
            let endpoint = Endpoint<CoachReply>(.post, ["api", "coach", "messages"], body: body)
            let response = try await app.stream(endpoint, accept: "text/event-stream")
            if response.isEventStream {
                var parser = ServerSentEventParser()
                for try await line in response.lines {
                    guard let event = parser.feed(line).flatMap(CoachStreamEvent.init) else { continue }
                    apply(event, to: turn.id)
                    if !conversation.replying { return }
                }
                if let event = parser.finish().flatMap(CoachStreamEvent.init) { apply(event, to: turn.id) }
                if conversation.replying { apply(.failed(.providerError), to: turn.id) }
            } else {
                let data = try await response.body()
                if response.status == 503 {
                    let reason = (try? MakarraJSON.decode(CoachOffline.self, from: data))?.error.reason
                    apply(.failed(CoachFailure(reason: reason)), to: turn.id)
                } else {
                    apply(.done(try MakarraJSON.decode(CoachReply.self, from: data)), to: turn.id)
                }
            }
        } catch APIError.conflict, APIError.unexpectedStatus(409, _) {
            if conversation.draft.isEmpty { conversation.draft = turn.message }
            perform { try await load() }
        } catch {
            apply(.failed(.providerError), to: turn.id)
        }
    }

    private func apply(_ event: CoachStreamEvent, to id: UUID) {
        if let old = conversation.apply(event, to: id) {
            decisionError = nil
            // The old action is already inert locally. Its dismissal must never clear the new one.
            Task { _ = try? await app.send(old.decision(accept: false)) }
        }
        guard let last = conversation.turns.last, last.id == id else { return }
        switch last.reply {
        case .answered(let text, _): VoiceOverAnnouncer.post(text)
        case .failed(let failure): VoiceOverAnnouncer.post(failure.message)
        case .waiting, .streaming, .resolved: break
        }
    }

    private func decide(_ card: CoachCard, accept: Bool) {
        guard conversation.canDecide(card) else { return }
        perform {
            decisionError = nil
            do {
                let receipt = try await app.send(card.decision(accept: accept))
                guard receipt.ok else { conversation.resolve(card, as: .expired); return }
                conversation.resolve(card, as: accept ? .saved : .dismissed)
                if accept { IntentRouter.shared.plansChanged += 1 }
                guard accept, let finished, conversation.draft.isEmpty,
                      [.start, .ready, .schedule].contains(card.kind) else { return }
                if presentation == .modal { dismiss() }
                await finished()
            } catch APIError.conflict, APIError.unexpectedStatus(409, _) {
                conversation.resolve(card, as: .expired)
            } catch {
                decisionError = String(localized: "Die Antwort des Servers fehlt. Prüfe deinen Trainingsstand.")
            }
        }
    }

    private func remove(_ path: String) async throws {
        let _: CoachReceipt = try await app.send(Endpoint(.delete, ["api", "coach", path]))
        conversation.load(CoachHistory(turns: []))
        proposed = true
        try await load()
    }
}

private struct CoachOffline: Decodable {
    struct Payload: Decodable { let reason: String? }
    let error: Payload
}
