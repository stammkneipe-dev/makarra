import Foundation
import Testing
@testable import Makarra

@MainActor
@Test func coachNeverReadsOfflineConsentOrChat() {
    #expect(!LoginState.isCacheable(["api", "coach", "status"]))
    #expect(!LoginState.isCacheable(["api", "coach", "history"]))
    let keys = LoginState.cacheReadPrefixes(affectedBy: ["api", "coach", "confirm"])
    #expect(keys.contains("GET api/program-runs"))
    #expect(keys.contains("GET api/plans"))
}

@Test func coachConfirmationUsesOnlyServerToken() throws {
    let data = Data(#"{"text":"switch","card":{"kind":"start","summary":"A → B","destructive":true,"token":"one"}}"#.utf8)
    let card = try #require(MakarraJSON.decode(CoachReply.self, from: data).card)
    #expect(card.destructive)
    #expect(card.kind == .start)
    let confirm = try card.decision(accept: true)
    #expect(confirm.path == ["api", "coach", "confirm"])
    #expect(try card.decision(accept: false).path.last == "dismiss")
    let body = try #require(confirm.body)
    #expect(try JSONDecoder().decode([String: String].self, from: body) == ["token": "one"])
}
