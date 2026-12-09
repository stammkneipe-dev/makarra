import Foundation
import Testing
@testable import MakarraWatch

/// Records which way each outbox payload went.
private final class FakeOutboxSession: OutboxSession {
    var isReachable: Bool
    var messages: [[String: Data]] = []
    var queued: [[String: Data]] = []

    init(reachable: Bool) {
        isReachable = reachable
    }

    func message(_ payload: [String: Data]) {
        messages.append(payload)
    }

    func replaceQueued(with payload: [String: Data]) {
        queued.append(payload)
    }
}

// Issue #222: a successful sendMessage does not reach a suspended phone app, so the outbox is
// always queued too.
@MainActor
@Suite("Watch outbox routing")
struct OutboxRoutingTests {
    private let payload = [SystemWatchChannel.key: Data("outbox".utf8)]

    @Test func reachablePhoneGetsTheMessageAndTheQueuedTransfer() {
        let session = FakeOutboxSession(reachable: true)
        SystemWatchChannel.send(payload, over: session)
        #expect(session.queued == [payload])
        #expect(session.messages == [payload])
    }

    @Test func unreachablePhoneGetsOnlyTheQueuedTransfer() {
        let session = FakeOutboxSession(reachable: false)
        SystemWatchChannel.send(payload, over: session)
        #expect(session.queued == [payload])
        #expect(session.messages.isEmpty)
    }
}
