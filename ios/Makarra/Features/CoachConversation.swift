import Foundation

/// A decision belongs to the reply that proposed it. Retiring a proposal drops its token.
enum CoachDecision: Equatable {
    case saved, dismissed, replaced, expired
}

struct CoachTurn: Identifiable, Equatable {
    let id = UUID()
    let message: String
    let answers: ProgramAnswers?
    let kickoff: Bool
    var reply: CoachReplyState

    var card: CoachCard? {
        if case .answered(_, let card) = reply { card } else { nil }
    }
}

struct CoachConversation {
    private(set) var turns: [CoachTurn] = []
    var draft = ""

    var replying: Bool { turns.last?.reply.isRunning == true }
    var pending: CoachCard? { turns.last(where: { $0.card != nil })?.card }

    var canSubmit: Bool {
        !replying && draft.utf16.count <= 1000 && draft.contains(where: { !$0.isWhitespace })
    }

    mutating func load(_ history: CoachHistory) {
        turns = history.turns.map {
            CoachTurn(message: $0.message, answers: nil, kickoff: false, reply: .answered(text: $0.reply, card: nil))
        }
    }

    mutating func submit() -> CoachTurn? {
        guard canSubmit else { return nil }
        let message = draft
        draft = ""
        return start(message)
    }

    @discardableResult
    mutating func start(_ message: String, answers: ProgramAnswers? = nil, kickoff: Bool = false) -> CoachTurn {
        let turn = CoachTurn(message: message, answers: answers, kickoff: kickoff, reply: .waiting(nil))
        turns.append(turn)
        return turn
    }

    mutating func retry() -> CoachTurn? {
        guard let last = turns.last, case .failed = last.reply else { return nil }
        turns.removeLast()
        return start(last.message, answers: last.answers, kickoff: last.kickoff)
    }

    /// Only a completed response with a new proposal can supersede an earlier one.
    @discardableResult
    mutating func apply(_ event: CoachStreamEvent, to id: UUID) -> CoachCard? {
        guard let index = turns.indices.last, turns[index].id == id, replying else { return nil }
        turns[index].reply.apply(event)
        guard case .answered(let text, let next?) = turns[index].reply,
              let old = turns.dropLast().last(where: { $0.card != nil })?.card else { return nil }
        if old.token == next.token {
            turns[index].reply = .answered(text: text, card: nil)
            return nil
        }
        retire(old, as: .replaced)
        return old
    }

    func canDecide(_ card: CoachCard) -> Bool {
        !replying && pending == card
    }

    mutating func resolve(_ card: CoachCard, as decision: CoachDecision) {
        guard canDecide(card) else { return }
        retire(card, as: decision)
    }

    private mutating func retire(_ card: CoachCard, as decision: CoachDecision) {
        guard let index = turns.lastIndex(where: { $0.card == card }),
              case .answered(let text, _) = turns[index].reply else { return }
        turns[index].reply = .resolved(text: text, summary: card.summary, decision: decision)
    }
}
