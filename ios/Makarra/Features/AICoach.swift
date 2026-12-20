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
}
private struct CoachHistory: Decodable, Sendable {
    struct Turn: Decodable, Sendable { let message, reply: String }
    let turns: [Turn]
}
private struct CoachLine: Identifiable, Equatable {
    let id = UUID()
    let body: String
    let mine: Bool
}

/// The message on its way and the coach's answer to it. It stays after a failure so "Nochmal"
/// can send the same text again.
struct CoachTurn: Equatable {
    let message: String
    let answers: ProgramAnswers?
    var reply: CoachReplyState
}

#if DEBUG
/// Fixed chat states for screenshots (`MAKARRA_DEMO_COACH`); the screen then sends nothing.
enum CoachDemoScene: String {
    case idle, streaming, card, error

    static var current: CoachDemoScene? {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_COACH"].flatMap(CoachDemoScene.init(rawValue:))
    }
}
#endif

struct AICoach: View {
    let app: LoginState
    var answers: ProgramAnswers?
    var preferences = ""
    var finished: (() async -> Void)?
    #if DEBUG
    var demo: CoachDemoScene?
    #endif

    static func available(in app: LoginState) async -> Bool {
        let status: CoachStatus? = try? await app.send(Endpoint(.get, ["api", "coach", "status"]))
        return status?.available == true && status?.provider != nil
    }
    private enum Phase { case loading, offline, consent(CoachProvider), chat }
    @State private var phase = Phase.loading
    @State private var lines: [CoachLine] = []
    @State private var turn: CoachTurn?
    @State private var pending: CoachCard?
    @State private var draft = ""
    @State private var busy = false
    @State private var proposed = false
    @State private var scroll = ScrollPosition(edge: .bottom)
    @State private var atBottom = true
    @Environment(\.dismiss) private var dismiss

    private var replying: Bool { turn?.reply.isRunning == true }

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
                    .disabled(busy || replying)
                }
            }
        }
        .tint(Color.kraftInk)
        .task {
            #if DEBUG
            if let demo {
                seed(demo)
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
        VStack(spacing: 0) {
            ScrollView {
                LazyVStack(spacing: 12) {
                    ForEach(lines) { line in
                        CoachBubble(mine: line.mine) {
                            if line.mine {
                                Text(verbatim: line.body)
                            } else {
                                Text(CoachMarkdown.render(line.body))
                            }
                        }
                    }
                    if let turn { reply(turn) }
                    if let pending { confirmation(pending) }
                }.padding()
            }
            .scrollPosition($scroll)
            .defaultScrollAnchor(.bottom)
            .scrollDismissesKeyboard(.interactively)
            .onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.contentOffset.y + geometry.containerSize.height >= geometry.contentSize.height - 40
            } action: { _, bottom in
                atBottom = bottom
            }
            .onChange(of: lines) { followBottom() }
            .onChange(of: turn) { followBottom() }
            .onChange(of: pending) { followBottom() }
            if pending == nil && draft.isEmpty && !busy && !replying {
                VStack(spacing: 8) {
                    ViewThatFits(in: .horizontal) {
                        HStack { planActions }
                        VStack { planActions }
                    }
                    Button("Wann ist mein nächstes Training?") {
                        draft = String(localized: "Wann ist mein nächstes Training?")
                    }
                }.buttonStyle(.bordered).tint(Color.kraftFill).padding(.horizontal)
            }
            HStack(alignment: .bottom) {
                TextField("Frage zum Training", text: $draft, axis: .vertical)
                    .lineLimit(1...4).textFieldStyle(.roundedBorder)
                    .disabled(pending != nil)
                Button {
                    submit(draft, answers: nil)
                } label: { Label("Senden", systemImage: "arrow.up.circle.fill").labelStyle(.iconOnly).font(.title) }
                    .tint(Color.kraftFill)
                    .disabled(busy || replying || pending != nil
                              || draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || draft.utf16.count > 1000)
            }.padding()
        }
    }

    @ViewBuilder private func reply(_ turn: CoachTurn) -> some View {
        switch turn.reply {
        case .waiting(let step):
            CoachBubble(mine: false) {
                if let step {
                    Text(step.hint).foregroundStyle(.secondary)
                } else {
                    TypingDots()
                }
            }
        case .streaming(let text):
            CoachBubble(mine: false) { Text(CoachMarkdown.render(text)) }
                .accessibilityHidden(true)
        case .answered:
            EmptyView()
        case .failed(let failure):
            VStack(alignment: .leading, spacing: 8) {
                Label(failure.message, systemImage: "exclamationmark.bubble")
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Nochmal") { retry() }
                    .buttonStyle(.bordered).tint(Color.kraftFill)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
        }
    }

    private func followBottom() {
        guard atBottom else { return }
        withAnimation(.easeOut(duration: 0.15)) { scroll.scrollTo(edge: .bottom) }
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
            Button(role: card.destructive ? .destructive : nil) { decide(card, accept: true) } label: {
                card.title.foregroundStyle(.white)
            }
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
            proposed = true
            start(request, answers: answers)
        }
    }

    /// The message shows at once; the answer follows in `turn`.
    private func submit(_ text: String, answers: ProgramAnswers?) {
        guard !busy, !replying else { return }
        draft = ""
        start(text, answers: answers)
    }

    private func start(_ text: String, answers: ProgramAnswers?) {
        lines.append(CoachLine(body: text, mine: true))
        run(CoachTurn(message: text, answers: answers, reply: .waiting(nil)))
    }

    /// Sends the failed message again under a new id; its bubble stays where it is.
    private func retry() {
        guard let turn, !replying, !busy else { return }
        run(CoachTurn(message: turn.message, answers: turn.answers, reply: .waiting(nil)))
    }

    private func run(_ next: CoachTurn) {
        turn = next
        Task {
            let outcome = await exchange(next.message, answers: next.answers)
            if case .consentMissing = outcome {
                turn = nil
                perform { try await load() }
            }
        }
    }

    private enum Outcome { case finished, consentMissing }

    /// Sends one message with `Accept: text/event-stream` and folds the answer into `turn`. Today's
    /// worker answers JSON; that path reads the same way.
    private func exchange(_ text: String, answers: ProgramAnswers?) async -> Outcome {
        let context = answers.map { CoachMessage.Context(frequency: $0.frequency.rawValue,
            equipment: $0.equipment.label, target: $0.frequency.weeklyTarget) }
        do {
            let body = try JSONEncoder().encode(CoachMessage(message: text, onboarding: context))
            let endpoint = Endpoint<CoachReply>(.post, ["api", "coach", "messages"], body: body)
            let response = try await app.stream(endpoint, accept: "text/event-stream")
            if response.isEventStream {
                var parser = ServerSentEventParser()
                for try await line in response.lines {
                    if let event = parser.feed(line).flatMap(CoachStreamEvent.init) { apply(event) }
                }
                if let event = parser.finish().flatMap(CoachStreamEvent.init) { apply(event) }
            } else {
                let data = try await response.body()
                if response.status == 503 {
                    apply(.failed(CoachFailure(reason: (try? MakarraJSON.decode(CoachOffline.self, from: data))?.error.reason)))
                } else {
                    apply(.done(try MakarraJSON.decode(CoachReply.self, from: data)))
                }
            }
        } catch APIError.conflict, APIError.unexpectedStatus(409, _) {
            // `consent_required` is not an `ErrorBody` code, so it arrives as an unexpected 409.
            return .consentMissing
        } catch {
            apply(.failed(.providerError))
        }
        finishTurn()
        return .finished
    }

    private func apply(_ event: CoachStreamEvent) {
        guard var current = turn else { return }
        current.reply.apply(event)
        turn = current
    }

    /// An answer becomes a normal chat line; VoiceOver reads it once, here.
    private func finishTurn() {
        guard var current = turn else { return }
        current.reply.finish()
        switch current.reply {
        case .answered(let text, let card):
            turn = nil
            if !text.isEmpty { lines.append(CoachLine(body: text, mine: false)) }
            pending = card
            VoiceOverAnnouncer.post(text)
        case .failed(let failure):
            turn = current
            VoiceOverAnnouncer.post(failure.message)
        case .waiting, .streaming:
            turn = current
        }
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
        turn = nil
        pending = nil
        proposed = true
        try await load()
    }

    #if DEBUG
    private func seed(_ scene: CoachDemoScene) {
        phase = .chat
        let question = String(localized: "Wann ist mein nächstes Training?")
        switch scene {
        case .idle:
            lines = []
        case .streaming:
            lines = [CoachLine(body: question, mine: true)]
            turn = CoachTurn(message: question, answers: nil,
                             reply: .streaming("Dein nächstes Training ist **morgen**:\n- Ganzkörper A\n- 5 Übungen, etwa 50 Minuten"))
        case .card:
            lines = [CoachLine(body: "Leg mir morgen Ganzkörper A an.", mine: true),
                     CoachLine(body: "Gern. Ich plane **Ganzkörper A** für morgen ein.", mine: false)]
            pending = CoachCard(kind: .schedule, summary: "Ganzkörper A\n\nMorgen · 5 Übungen", token: "demo", destructive: false)
        case .error:
            lines = [CoachLine(body: question, mine: true)]
            turn = CoachTurn(message: question, answers: nil, reply: .failed(.providerLimit))
        }
    }
    #endif
}

private struct CoachOffline: Decodable {
    struct Payload: Decodable { let reason: String? }
    let error: Payload
}

/// One chat bubble: the user's on the right in `kraftFill`, the coach's on the left on `surface`.
private struct CoachBubble<Content: View>: View {
    let mine: Bool
    @ViewBuilder let content: Content

    var body: some View {
        content
            .textSelection(.enabled)
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(mine ? Color.white : Color.primary)
            .padding(.horizontal, 14).padding(.vertical, 10)
            .background(mine ? Color.kraftFill : Color.surface, in: RoundedRectangle(cornerRadius: 18))
            .frame(maxWidth: 520, alignment: mine ? .trailing : .leading)
            .padding(mine ? .leading : .trailing, 48)
            .frame(maxWidth: .infinity, alignment: mine ? .trailing : .leading)
    }
}

/// Three dots that pulse in turn; still dots with reduce motion.
private struct TypingDots: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.3)) { context in
            let step = Int(context.date.timeIntervalSinceReferenceDate / 0.3) % 3
            HStack(spacing: 5) {
                ForEach(0..<3, id: \.self) { index in
                    Circle()
                        .frame(width: 8, height: 8)
                        .opacity(reduceMotion || index == step ? 0.8 : 0.3)
                }
            }
            .foregroundStyle(.secondary)
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.25), value: step)
        }
        .padding(.vertical, 6)
        .accessibilityElement()
        .accessibilityLabel(Text("Der Coach schreibt …"))
    }
}
