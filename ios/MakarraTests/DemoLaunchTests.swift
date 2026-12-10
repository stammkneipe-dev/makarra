import Foundation
import Testing
@testable import Makarra

/// The offline launch behind the accessibility audit (#204). Its canned answers must decode into
/// the app's types, or a screen would audit its error state instead of its content.
@MainActor
@Suite("Demo launch for the accessibility audit")
struct DemoLaunchTests {
    @Test func signedOutHasNoToken() {
        #expect(!DemoLaunch.signedOut.login().hasToken)
    }

    @Test func emptyRestoresSignedInWithoutNetwork() async {
        let app = DemoLaunch.empty.login()
        await app.restore()
        guard case .signedIn(let profile) = app.state else {
            Issue.record("expected signed in, got \(app.state)")
            return
        }
        #expect(profile.displayName == "Demo")
    }

    @Test func everyScreenRouteDecodes() async throws {
        let app = DemoLaunch.empty.login()
        let today = try #require(CalendarDate.today(now: Date()))
        let end = try #require(today.adding(days: 6))
        // Only yesterday's finished plan, so Kraft still shows nothing planned and the detail a "nicht gemacht" row.
        let plans = try await app.send(.plans(from: today, to: end)).plans
        #expect(plans.map(\.status) == [.done])
        #expect(plans.allSatisfy { $0.plannedOn < today })
        #expect(PlannedEntries.plan(of: "s-1", in: plans)?.exercises.count == 2)
        #expect(try await app.send(.templates).templates.isEmpty)
        #expect(try await app.send(.programs).programs.isEmpty)
        #expect(try await app.send(.currentProgramRun).run == nil)
        #expect(try await app.send(.programRuns).runs.isEmpty)
        #expect(try await app.send(.weeks(8)).target == 3)
        #expect(try await app.send(.progressionOverview(weeks: 8)).exercises.isEmpty)
        #expect(try await app.send(.muscleVolume(weeks: 8)).summary.isEmpty)
        #expect(try await app.send(.bodyweight(limit: 100)).entries.count == 1)
        #expect(try await app.send(.trend(weeks: 26)).latest?.weightKg == 84.2)
        #expect(try await app.send(.export).user.email == "demo@example.com")
        #expect(try await app.send(.tokens).tokens.count == 1)
        #expect(try await app.send(.entitlement).tier == "none")
        #expect(try await app.send(.exerciseSettings(id: "bench")).settings.isEmpty)
        let yesterday = try #require(today.adding(days: -1))
        let sessions = try await app.send(.sessions(limit: 20)).sessions
        #expect(sessions.count == 3)
        #expect(sessions.allSatisfy { $0.performedOn == yesterday })
        #expect(try await app.send(.sessions(limit: 20, type: .bike)).sessions.count == 1)
    }

    @Test func writesAreRefused() async throws {
        let app = DemoLaunch.empty.login()
        await #expect(throws: APIError.self) {
            _ = try await app.send(.deleteSession(id: "s-1"))
        }
    }

    @Test func liveDraftHasADoneSetAndARunningRest() throws {
        let now = Date()
        let draft = try #require(DemoLaunch.liveDraft(now: now))
        #expect(draft.doneWorkSetCount == 1)
        #expect(draft.canFinish)
        #expect(draft.rest.remaining(at: now) == 600)
        guard case .completeNext = draft.floatingAction else {
            Issue.record("expected the floating button to check off the next set")
            return
        }
    }

    @Test func liveTrainingStartsFromTheSeededDraft() {
        let app = DemoLaunch.live.login()
        #expect(DemoLaunch.live.training(app: app).draft?.title == "Oberkörper A")
        #expect(DemoLaunch.empty.training(app: app).draft == nil)
    }
}
