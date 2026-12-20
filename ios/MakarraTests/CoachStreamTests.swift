import Foundation
import Testing
@testable import Makarra

private func events(_ body: String) -> [ServerSentEvent] {
    var parser = ServerSentEventParser()
    // Split by UTF-16 like the byte reader: "\r\n" is one Swift Character.
    var out = body.components(separatedBy: "\n").compactMap { parser.feed($0) }
    if let last = parser.finish() { out.append(last) }
    return out
}

private func fold(_ body: String) -> CoachReplyState {
    var state = CoachReplyState.waiting(nil)
    for event in events(body).compactMap(CoachStreamEvent.init) { state.apply(event) }
    state.finish()
    return state
}

@Suite("Coach stream")
struct CoachStreamTests {
    @Test func parserSplitsEventsOnBlankLines() {
        let parsed = events("event: status\ndata: {\"step\":\"thinking\"}\n\n: ping\nevent: delta\r\ndata: {\"text\":\"Hi\"}\r\n\r\n")
        #expect(parsed == [ServerSentEvent(name: "status", data: #"{"step":"thinking"}"#),
                           ServerSentEvent(name: "delta", data: #"{"text":"Hi"}"#)])
    }

    @Test func parserJoinsDataLinesAndDefaultsTheName() {
        #expect(events("data: a\ndata:b\n\n") == [ServerSentEvent(name: "message", data: "a\nb")])
    }

    @Test func parserDispatchesALastEventWithoutBlankLine() {
        #expect(events("event: done\ndata: {}") == [ServerSentEvent(name: "done", data: "{}")])
    }

    @Test func deltasAppendInOrderAndDoneWins() {
        let body = """
        event: status
        data: {"step":"reading","tool":"list_plans"}

        event: delta
        data: {"text":"Mor"}

        event: delta
        data: {"text":"gen"}

        event: done
        data: {"text":"Morgen.","card":null}

        """
        #expect(fold(body) == .answered(text: "Morgen.", card: nil))
    }

    @Test func statusShowsOnlyBeforeText() {
        var state = CoachReplyState.waiting(nil)
        state.apply(.status(.reading))
        #expect(state == .waiting(.reading))
        state.apply(.delta("A"))
        state.apply(.status(.thinking))
        #expect(state == .streaming("A"))
    }

    @Test func whitespaceIsNotAnAnswer() {
        var state = CoachReplyState.waiting(.reading)
        state.apply(.delta(" \n "))
        #expect(state == .waiting(.reading))
        state.apply(.delta("Drei"))
        state.apply(.delta(" "))
        state.apply(.delta("Sätze"))
        #expect(state == .streaming("Drei Sätze"))
    }

    @Test func legacyCardKeepsStreamedAdvice() {
        let body = """
        event: delta
        data: {"text":"Lass zwei Wiederholungen im Tank."}

        event: done
        data: {"text":"","card":{"kind":"schedule","summary":"A","destructive":false,"token":"one"}}

        """
        #expect(fold(body) == .answered(text: "Lass zwei Wiederholungen im Tank.",
                                       card: CoachCard(kind: .schedule, summary: "A", token: "one", destructive: false)))
    }

    @Test(arguments: ["", "  ", "Beine\n3 × 8"])
    func legacyJSONCardHasADistinctReply(text: String) {
        let card = CoachCard(kind: .schedule, summary: "Beine\n3 × 8", token: "one", destructive: false)
        var state = CoachReplyState.waiting(nil)
        state.apply(.done(CoachReply(text: text, card: card)))
        guard case .answered(let reply, let suggestion) = state else {
            Issue.record("missing reply")
            return
        }
        #expect(suggestion == card)
        #expect(!reply.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        #expect(!reply.contains(card.summary))
    }

    @Test func legacyStreamAppendsTheSummaryToTheAdvice() {
        let card = CoachCard(kind: .schedule, summary: "Beine\n3 × 8", token: "one", destructive: false)
        var state = CoachReplyState.waiting(nil)
        state.apply(.delta("So hast du einen Tag Pause."))
        state.apply(.delta(card.summary))
        state.apply(.card(card))
        state.apply(.done(CoachReply(text: card.summary, card: card)))
        #expect(state == .answered(text: "So hast du einen Tag Pause.", card: card))
    }

    @Test(arguments: [("daily_limit", CoachFailure.dailyLimit), ("provider_limit", .providerLimit),
                      ("provider_error", .providerError), ("brand_new", .providerError)])
    func errorEventMapsReason(reason: String, failure: CoachFailure) {
        let body = "event: delta\ndata: {\"text\":\"x\"}\n\nevent: error\ndata: {\"code\":\"coach_offline\",\"reason\":\"\(reason)\",\"retryAfter\":60}\n\n"
        #expect(fold(body) == .failed(failure))
    }

    @Test func aBrokenStreamIsAProviderError() {
        #expect(fold("event: delta\ndata: {\"text\":\"halb\"}\n\n") == .failed(.providerError))
    }

    @Test func unknownEventsAndBadDataAreSkipped() {
        let body = "event: future\ndata: {}\n\nevent: delta\ndata: nope\n\nevent: done\ndata: {\"text\":\"ok\",\"card\":null}\n\n"
        #expect(fold(body) == .answered(text: "ok", card: nil))
    }

    @Test func toolCardKeepsTitleAndUnknownKindStillDecodes() throws {
        let body = """
        event: done
        data: {"text":"","card":{"kind":"tool","title":"Körpergewicht eintragen","summary":"84 kg","destructive":false,"token":"t"}}

        """
        guard case .answered(_, let card) = fold(body), let card else {
            Issue.record("expected a card")
            return
        }
        #expect(card.kind == .tool)
        #expect(card.label == "Körpergewicht eintragen")
        let future = try MakarraJSON.decode(CoachCard.self, from: Data(#"{"kind":"teleport","summary":"S","destructive":true,"token":"u"}"#.utf8))
        #expect(future.kind == .unknown)
        #expect(future.label == nil)
        #expect(try future.decision(accept: true).path.last == "confirm")
    }

    @Test func failureCopyMatchesTheContract() {
        #expect(CoachFailure.dailyLimit.message == String(localized: "Tageslimit erreicht. Morgen geht's weiter."))
        #expect(CoachFailure(reason: nil) == .providerError)
    }

    @Test func markdownRendersBoldAndBullets() {
        let rendered = CoachMarkdown.render("**Morgen**\n- Kniebeuge")
        #expect(String(rendered.characters) == "Morgen\n• Kniebeuge")
        let bold = rendered.runs.first { $0.inlinePresentationIntent?.contains(.stronglyEmphasized) == true }
        #expect(bold.map { String(rendered[$0.range].characters) } == "Morgen")
    }
}

/// Lines in order from a fixed body, with a chosen content type and status.
private struct LineTransport: HTTPTransport {
    let status: Int
    let contentType: String
    let body: String

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let url = request.url ?? URL(filePath: "/")
        guard let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": contentType]) else {
            throw URLError(.badServerResponse)
        }
        #expect(request.value(forHTTPHeaderField: "Accept") == "text/event-stream")
        return (Data(body.utf8), response)
    }
}

private struct Token: TokenSource {
    func token() throws(TokenStoreError) -> String? { "ft_test" }
}

@Suite("Coach stream transport")
struct CoachStreamTransportTests {
    private let endpoint = Endpoint<CoachReply>(.post, ["api", "coach", "messages"], body: Data("{}".utf8))

    @Test func eventStreamIsRecognised() async throws {
        let client = APIClient(transport: LineTransport(status: 200, contentType: "text/event-stream; charset=utf-8", body: "event: done\ndata: {}\n\n"), tokens: Token())
        let response = try await client.stream(endpoint, accept: "text/event-stream")
        #expect(response.isEventStream)
        var lines: [String] = []
        for try await line in response.lines { lines.append(line) }
        #expect(lines == ["event: done", "data: {}", "", ""])
    }

    @Test func jsonFallbackKeepsTheBody() async throws {
        let json = #"{"text":"Hallo","card":null}"#
        let client = APIClient(transport: LineTransport(status: 200, contentType: "application/json", body: json), tokens: Token())
        let response = try await client.stream(endpoint, accept: "text/event-stream")
        #expect(!response.isEventStream)
        #expect(try MakarraJSON.decode(CoachReply.self, from: try await response.body()).text == "Hallo")
    }
}
