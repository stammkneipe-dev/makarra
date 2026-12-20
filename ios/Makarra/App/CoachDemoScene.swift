#if DEBUG
import Foundation

/// Offline German conversation fixtures for simulator captures and the composer UI test.
enum CoachDemoScene: String {
    case idle, typing, streaming, card, followup, replaced, error, week

    static var current: CoachDemoScene? {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_COACH"].flatMap(CoachDemoScene.init(rawValue:))
    }

    static let answer = "Drei Sätze geben dir genug Übung. Wenn die Technik nachlässt, reichen heute auch zwei."

    /// The follow-up scene has a revision ready to send. Other scenes answer a question via JSON.
    func response(to request: URLRequest) -> (Data, URLResponse)? {
        guard let url = request.url, request.httpMethod == "POST" else { return nil }
        let body: String
        let type: String
        switch url.path() {
        case "/api/coach/messages" where self == .followup:
            type = "text/event-stream"
            body = #"""
            event: status
            data: {"step":"thinking"}

            event: delta
            data: {"text":"Klar, zwei Sätze reichen."}

            event: done
            data: {"text":"Klar, zwei Sätze reichen. Lass dir für die letzten Wiederholungen Zeit.","card":{"kind":"schedule","summary":"Morgen · Ganzkörper\nKniebeugen: 2 × 8 · 40 kg\nRudern: 2 × 10 · 32 kg\nUnterarmstütz: 2 × 30 s","destructive":false,"token":"revised"}}

            """#
        case "/api/coach/messages":
            type = "application/json"
            body = #"{"text":"\#(Self.answer)","card":null}"#
        case "/api/coach/confirm", "/api/coach/dismiss":
            type = "application/json"
            body = #"{"ok":true}"#
        default: return nil
        }
        let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: ["Content-Type": type])
        return (Data(body.utf8), response ?? URLResponse())
    }

    var conversation: CoachConversation {
        var chat = CoachConversation()
        guard self != .idle else { return chat }
        let message = self == .week ? "Was kann ich nächste Woche trainieren?" : "Morgen habe ich 30 Minuten. Was passt da rein?"
        let turn = chat.start(message)
        chat.apply(.status(.reading), to: turn.id)
        if self == .typing { return chat }
        if self == .error {
            chat.apply(.failed(.providerLimit), to: turn.id)
            return chat
        }
        if self == .week {
            let summary = ["Montag", "Mittwoch", "Freitag"].map { day in
                """
                \(day) · Ganzkörper
                Kniebeugen: 3 × 8 · 40 kg · ⏱ 90 s
                Rudern: 3 × 10 · 32 kg · ⏱ 90 s
                Bankdrücken: 3 × 8 · 30 kg · ⏱ 90 s
                Klimmzüge: 3 × 6 · ⏱ 90 s
                Unterarmstütz: 2 × 30 s · ⏱ 60 s
                """
            }.joined(separator: "\n\n")
            let card = CoachCard(kind: .schedule, summary: summary, token: "week", destructive: false)
            chat.apply(.delta(summary), to: turn.id)
            chat.apply(.done(CoachReply(text: summary, card: card)), to: turn.id)
            return chat
        }
        let opening = "Ich würde mit **Kniebeugen** anfangen. Danach"
        chat.apply(.delta(opening), to: turn.id)
        if self == .streaming { return chat }
        let response = opening + " hast du noch Zeit fürs Rudern und ein bisschen Rumpftraining."
        let summary = "Morgen · Ganzkörper\nKniebeugen: 3 × 8 · 40 kg\nRudern: 3 × 10 · 32 kg\nUnterarmstütz: 2 × 30 s"
        let card = CoachCard(kind: .schedule, summary: summary, token: "demo", destructive: false)
        chat.apply(.done(CoachReply(text: response, card: card)), to: turn.id)
        if self == .followup {
            let next = chat.start("Warum drei Sätze?")
            chat.apply(.done(CoachReply(text: Self.answer, card: nil)), to: next.id)
            chat.draft = "Dann lieber nur zwei."
        }
        if self == .replaced {
            let revision = chat.start("Dann lieber nur zwei.")
            let shorter = "Morgen · Ganzkörper\nKniebeugen: 2 × 8 · 40 kg\nRudern: 2 × 10 · 32 kg\nUnterarmstütz: 2 × 30 s"
            let next = CoachCard(kind: .schedule, summary: shorter, token: "revised", destructive: false)
            chat.apply(.done(CoachReply(text: "Klar, zwei Sätze reichen. Lass dir für die letzten Wiederholungen Zeit.", card: next)),
                       to: revision.id)
            chat.draft = "Und am Freitag?"
        }
        return chat
    }
}
#endif
