import Foundation
import Testing
@testable import Makarra

struct FirstRunTests {
    @Test func frequencyMapsToTheWeeklyTarget() {
        #expect(ProgramAnswers.Frequency.allCases.map(\.weeklyTarget) == [1, 2, 3, 4, 5])
        #expect(ProgramAnswers().frequency.weeklyTarget == 2)
    }

    @Test func answersPickTheLiveLowFrequencyPlans() {
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .one, experience: .new, equipment: .gym)) == "ganzkoerper-einsteiger-1")
        #expect(ProgramSuggestion.bestID(ProgramAnswers()) == "ganzkoerper-einsteiger-2")
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .one, experience: .overAYear, equipment: .dumbbells)) == "kurzhantel-ganzkoerper-1")
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .two, experience: .new, equipment: .dumbbells)) == "kurzhantel-ganzkoerper-2")
    }

    @Test func activityIsFreshOnlyWithoutSessionsAndRuns() {
        #expect(AccountActivity(sessions: 0, currentRun: false, pastRuns: 0) == .fresh)
        #expect(AccountActivity(sessions: 1, currentRun: false, pastRuns: 0) == .active)
        #expect(AccountActivity(sessions: 0, currentRun: true, pastRuns: 0) == .active)
        #expect(AccountActivity(sessions: 0, currentRun: false, pastRuns: 2) == .active)
        #expect(AccountActivity(sessions: nil, currentRun: false, pastRuns: 0) == .unknown)
        #expect(AccountActivity(sessions: 0, currentRun: nil, pastRuns: 0) == .unknown)
    }

    @Test func showsOnlyToAnUnseenFreshAccount() {
        #expect(FirstRunRule.shouldShow(seen: false, activity: .fresh))
        #expect(!FirstRunRule.shouldShow(seen: true, activity: .fresh))
        #expect(!FirstRunRule.shouldShow(seen: false, activity: .active))
        #expect(!FirstRunRule.shouldShow(seen: false, activity: .unknown))
    }

    @Test func seenIsPerAccount() throws {
        let suite = "FirstRunTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let store = FirstRunSeenStore(defaults: defaults)
        store.markSeen(userID: "u-1")
        #expect(store.isSeen(userID: "u-1"))
        #expect(!store.isSeen(userID: "u-2"))
    }

    @Test func onlyHealthCannotBeSkipped() {
        #expect(FirstRunStep.allCases.filter { !$0.isSkippable } == [.health])
        #expect(FirstRunStep.allCases.map(\.rawValue) == [1, 2, 3, 4, 5])
    }

    @Test func requestTimeoutReturnsWhenTheOperationCompletes() async {
        #expect(await TaskTimeout.completed(timeout: .seconds(5)) {})
        #expect(!(await TaskTimeout.completed(timeout: .seconds(5)) { throw CancellationError() }))
    }

    @Test func requestTimeoutGivesUpOnAnOperationThatNeverCallsBack() async {
        let clock = ContinuousClock()
        let started = clock.now
        let completed = await TaskTimeout.completed(timeout: .milliseconds(80)) {
            try await Task.sleep(for: .seconds(60))
        }
        #expect(!completed)
        #expect(clock.now - started < .seconds(5))
    }

    @Test func requestTimeoutPassesOnAValueAndThrowsOnTimeout() async throws {
        let value = try await TaskTimeout.value(timeout: .seconds(5)) { "Makarra" }
        #expect(value == "Makarra")
        await #expect(throws: TaskTimeout.TimedOut.self) {
            try await TaskTimeout.value(timeout: .milliseconds(80)) {
                try await Task.sleep(for: .seconds(60))
                return "late"
            }
        }
    }
}
