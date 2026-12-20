import Foundation
import Testing
@testable import Makarra

@Suite("Trainer conversation")
struct CoachConversationTests {
    private let first = CoachCard(kind: .schedule, summary: "Mo · A", token: "first", destructive: false)
    private let revised = CoachCard(kind: .schedule, summary: "Mi · A", token: "second", destructive: false)

    @Test func adviceStaysWithThePlanWhenIAskAQuestion() throws {
        var chat = CoachConversation()
        chat.draft = "Was passt am Montag?"
        let submitted = chat.submit()
        let plan = try #require(submitted)
        chat.draft = "Warum drei Sätze?"
        #expect(chat.submit() == nil)
        let answer = CoachReply(text: "Du hast am Sonntag Pause.", card: first)
        chat.apply(.done(answer), to: plan.id)
        #expect(chat.draft == "Warum drei Sätze?")
        let asked = chat.submit()
        let question = try #require(asked)
        #expect(!chat.canDecide(first))
        chat.apply(.delta("So hast du"), to: question.id)
        #expect(chat.turns.last?.reply == .streaming("So hast du"))
        chat.apply(.done(CoachReply(text: "So hast du genug Volumen.", card: nil)), to: question.id)
        #expect(chat.turns.first?.reply == .answered(text: answer.text, card: first))
        #expect(chat.turns.last?.reply == .answered(text: "So hast du genug Volumen.", card: nil))
        #expect(chat.canDecide(first))
    }

    @Test func onlyANewCompletedCardCanReplaceThePendingOne() throws {
        var chat = CoachConversation()
        let plan = chat.start("Montag?")
        chat.apply(.done(CoachReply(text: "So passt es.", card: first)), to: plan.id)
        chat.draft = "Lieber Mittwoch"
        let request = chat.submit()
        let revision = try #require(request)
        chat.draft = "Und Freitag?"
        #expect(chat.apply(.card(revised), to: revision.id) == nil)
        #expect(chat.pending == first)
        chat.apply(.failed(.providerError), to: revision.id)
        #expect(chat.canDecide(first))

        let retried = chat.retry()
        let retry = try #require(retried)
        #expect(retry.message == revision.message)
        #expect(chat.turns.count == 2)
        let result = CoachStreamEvent.done(CoachReply(text: "Klar.", card: revised))
        #expect(chat.apply(result, to: revision.id) == nil)
        #expect(chat.pending == first)
        #expect(chat.apply(result, to: retry.id) == first)
        #expect(chat.turns.first?.reply == .resolved(text: "So passt es.", summary: first.summary, decision: .replaced))
        #expect(!chat.canDecide(first))
        #expect(chat.canDecide(revised))
        chat.resolve(first, as: .saved)
        #expect(chat.pending == revised)
        #expect(chat.draft == "Und Freitag?")
    }

    @Test(arguments: [CoachDecision.saved, .dismissed, .expired])
    func receiptsRetireOnlyTheirOwnCardAndPreserveMyDraft(_ decision: CoachDecision) {
        var chat = CoachConversation()
        let plan = chat.start("Montag?")
        let reply = CoachReply(text: "Ich schlage Montag vor.", card: first)
        chat.apply(.done(reply), to: plan.id)
        let followup = chat.start("Also Montag?")
        #expect(chat.apply(.done(reply), to: followup.id) == nil)
        #expect(chat.turns.compactMap(\.card) == [first])
        chat.draft = "Dann am Mittwoch"
        chat.resolve(first, as: decision)
        #expect(!chat.canDecide(first))
        #expect(chat.turns.first?.reply == .resolved(text: reply.text, summary: first.summary, decision: decision))
        #expect(chat.draft == "Dann am Mittwoch")
    }
}
