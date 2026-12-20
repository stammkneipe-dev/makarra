import Foundation

/// What the coach does before its first word, from a `status` event.
enum CoachStep: Equatable, Sendable {
    case thinking
    case reading

    /// VoiceOver detail for the fixed-size typing indicator.
    var hint: String {
        switch self {
        case .thinking: String(localized: "Denkt nach …")
        case .reading: String(localized: "Schaut in deine Daten …")
        }
    }
}

/// Why a reply did not arrive. Unknown reasons and network failures read as `providerError`.
enum CoachFailure: Equatable, Sendable {
    case dailyLimit
    case providerLimit
    case providerError

    init(reason: String?) {
        switch reason {
        case "daily_limit": self = .dailyLimit
        case "provider_limit": self = .providerLimit
        default: self = .providerError
        }
    }

    var message: String {
        switch self {
        case .dailyLimit: String(localized: "Tageslimit erreicht. Morgen geht's weiter.")
        case .providerLimit: String(localized: "Der Coach ist gerade ausgelastet. Versuch es gleich nochmal.")
        case .providerError: String(localized: "Der Coach antwortet gerade nicht. Versuch es gleich nochmal.")
        }
    }
}

/// One event of `POST /api/coach/messages` with `Accept: text/event-stream`.
enum CoachStreamEvent: Equatable, Sendable {
    case status(CoachStep)
    case delta(String)
    case card(CoachCard)
    case done(CoachReply)
    case failed(CoachFailure)

    private struct Status: Decodable { let step: String }
    private struct Delta: Decodable { let text: String }
    private struct Offline: Decodable { let reason: String? }

    /// Nil for an event this app does not know or cannot read, so a newer worker never breaks the reply.
    init?(_ event: ServerSentEvent) {
        let data = Data(event.data.utf8)
        switch event.name {
        case "status":
            guard let status = try? MakarraJSON.decode(Status.self, from: data) else { return nil }
            self = .status(status.step == "reading" ? .reading : .thinking)
        case "delta":
            guard let delta = try? MakarraJSON.decode(Delta.self, from: data) else { return nil }
            self = .delta(delta.text)
        case "card":
            guard let card = try? MakarraJSON.decode(CoachCard.self, from: data) else { return nil }
            self = .card(card)
        case "done":
            guard let reply = try? MakarraJSON.decode(CoachReply.self, from: data) else { return nil }
            self = .done(reply)
        case "error":
            self = .failed(CoachFailure(reason: (try? MakarraJSON.decode(Offline.self, from: data))?.reason))
        default:
            return nil
        }
    }
}

/// The coach's answer to one message, from the first moment to the last event.
enum CoachReplyState: Equatable, Sendable {
    /// No visible text yet.
    case waiting(CoachStep?)
    case streaming(String)
    case answered(text: String, card: CoachCard?)
    case resolved(text: String, summary: String, decision: CoachDecision)
    case failed(CoachFailure)

    var isRunning: Bool {
        switch self {
        case .waiting, .streaming: true
        case .answered, .resolved, .failed: false
        }
    }

    /// Folds one event in. A finished reply ignores everything after it.
    mutating func apply(_ event: CoachStreamEvent) {
        guard isRunning else { return }
        switch event {
        case .status(let step):
            if case .waiting = self { self = .waiting(step) }
        case .delta(let chunk):
            if case .streaming(let text) = self {
                self = .streaming(text + chunk)
            } else if chunk.contains(where: { !$0.isWhitespace }) {
                self = .streaming(chunk)
            }
        case .card:
            // `done` repeats the card; until then the text keeps streaming.
            break
        case .done(let reply):
            let streamed = if case .streaming(let text) = self { text } else { "" }
            let text = reply.displayText(streamed: streamed)
            self = text.isEmpty ? .failed(.providerError) : .answered(text: text, card: reply.card)
        case .failed(let failure):
            self = .failed(failure)
        }
    }

    /// The stream ended without `done` or `error`: the connection broke.
    mutating func finish() {
        if isRunning { self = .failed(.providerError) }
    }
}

extension CoachReply {
    /// Older servers send the card summary both as the last delta and as the entire final answer.
    /// Keep any advice before it; the unmodified summary belongs only in the proposal.
    func displayText(streamed: String) -> String {
        let final = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let summary = card?.summary.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !final.isEmpty && final != summary { return final }

        var advice = streamed.trimmingCharacters(in: .whitespacesAndNewlines)
        if !summary.isEmpty && advice.hasSuffix(summary) {
            advice = String(advice.dropLast(summary.count)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if advice.isEmpty && card != nil {
            return String(localized: "Wie passt das für dich? Sag mir gern, was du ändern möchtest.")
        }
        return advice
    }
}

/// Chat text with **bold**, *italic*, `code` and `-`/`*`/`1.` lists, as the coach writes it.
enum CoachMarkdown {
    static func render(_ text: String) -> AttributedString {
        let lines = text.split(separator: "\n", omittingEmptySubsequences: false).map { line -> String in
            let indent = line.prefix { $0 == " " }
            let rest = line.dropFirst(indent.count)
            if rest.hasPrefix("- ") || rest.hasPrefix("* ") || rest.hasPrefix("+ ") {
                return indent + "• " + rest.dropFirst(2)
            }
            return String(line)
        }
        let source = lines.joined(separator: "\n")
        let options = AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        return (try? AttributedString(markdown: source, options: options)) ?? AttributedString(source)
    }
}
