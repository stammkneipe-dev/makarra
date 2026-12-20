import Foundation
import Testing
@testable import Makarra

@MainActor
struct NavigationTests {
    @Test func oldTabNamesLandOnTheirNewHome() {
        #expect(LegacyTab.kraft.destination == .heute)
        #expect(LegacyTab.tracking.destination == .progress(.body))
        #expect(LegacyTab.verlauf.destination == .progress(.history))
        #expect(LegacyTab.einstellungen.destination == .settings)
    }

    @Test func oldTabNamesStillReachATab() {
        #expect(LegacyTab.kraft.destination.tab == .heute)
        #expect(LegacyTab.tracking.destination.tab == .fortschritt)
        #expect(LegacyTab.verlauf.destination.tab == .fortschritt)
        #expect(LegacyTab.einstellungen.destination.tab == nil)
    }

    @Test func profileIsNotATab() {
        #expect(AppDestination.profile.tab == nil)
        #expect(AppDestination.profile.opensProfile)
        #expect(AppDestination.settings.opensProfile)
        #expect(!AppDestination.heute.opensProfile)
    }

    @Test func progressSectionsKeepTheirOrder() {
        #expect(ProgressSection.allCases.map(\.title) == ["Übersicht", "Verlauf", "Körper"])
        #expect(AppDestination.progress(.history).progressSection == .history)
        #expect(AppDestination.progress(.body).tab == .fortschritt)
    }

    @Test func intentDestinationsFollowTheNewTabs() {
        #expect(IntentRouter.Request.startWorkout.destination == .heute)
        #expect(IntentRouter.Request.addEntry(.weight).destination == .progress(.body))
        #expect(IntentRouter.Request.showProgram(id: "p1").destination == .plan)
        #expect(IntentRouter.Request.legacy(.verlauf).destination == .progress(.history))
    }

    @Test func weekIsMondayToSunday() throws {
        let wednesday = try #require(CalendarDate("2026-12-16"))
        let week = PlanWeek.containing(wednesday)
        #expect(week.start == wednesday.isoWeekStart)
        #expect(week.days.count == 7)
        #expect(week.days.first == week.start)
        #expect(week.days.last == week.end)
        #expect(week.contains(wednesday))
        let sunday = try #require(CalendarDate("2026-12-20"))
        #expect(PlanWeek.containing(sunday).start == week.start)
    }

    @Test func weeksPageForwardAndBackToTheSameStart() throws {
        let day = try #require(CalendarDate("2026-12-16"))
        let week = PlanWeek.containing(day)
        let next = week.shifting(by: 1)
        #expect(next.start == week.start.adding(days: 7))
        #expect(next.shifting(by: -1).start == week.start)
        #expect(week.date(for: .monday) == week.start)
        #expect(week.weekday(of: week.start) == .monday)
    }

    @Test func weekRangeIsWrittenInTheLocale() throws {
        let day = try #require(CalendarDate("2026-12-16"))
        let label = PlanWeek.containing(day).rangeLabel(locale: Locale(identifier: "de_DE"))
        #expect(label.contains("Dezember"))
        #expect(label.contains("2026"))
        #expect(!label.contains("2026-12"))
    }

    @Test func weekRangeKeepsBothYears() throws {
        let day = try #require(CalendarDate("2026-12-30"))
        let label = PlanWeek.containing(day).rangeLabel(locale: Locale(identifier: "de_DE"))
        #expect(label.contains("2026"))
        #expect(label.contains("2027"))
    }

    @Test func profileInitialsComeFromTheDisplayName() {
        #expect(ProfileModel.initials(from: "Henry Sachs") == "HS")
        #expect(ProfileModel.initials(from: "Henry") == "H")
        #expect(ProfileModel.initials(from: "  ") == "")
    }

    /// A tap during a week load stays: the load never writes the selection back.
    @Test func tappingADayDuringALoadKeepsIt() async throws {
        let loader = DelayedWeekLoader()
        let week = PlanWeek.containing(try #require(CalendarDate("2026-12-16")))
        let model = PlanWeekModel(week: week) { from, _ in try await loader.load(from) }
        let load = Task { await model.load() }
        await loader.waitUntilStarted(week.start)

        let wednesday = week.days[2]
        model.select(wednesday)
        await loader.finish(week.start, with: [try plan("first", on: week.start)])
        await load.value

        #expect(model.selected == wednesday)
        #expect(model.plans.map(\.id) == ["first"])
        #expect(model.phase == .loaded)
    }

    /// A slow answer for an older week must not overwrite the newer week's plans or phase.
    @Test func aSlowWeekCannotOverwriteTheLatestOne() async throws {
        let loader = DelayedWeekLoader()
        let first = PlanWeek.containing(try #require(CalendarDate("2026-12-16")))
        let second = first.shifting(by: 1)
        let model = PlanWeekModel(week: first) { from, _ in try await loader.load(from) }

        let slow = Task { await model.load() }
        await loader.waitUntilStarted(first.start)

        model.show(second, today: nil)
        #expect(model.selected == second.start, "selection must change with the week, before the load")
        let fast = Task { await model.load() }
        await loader.waitUntilStarted(second.start)
        await loader.finish(second.start, with: [try plan("newer", on: second.start)])
        await fast.value
        #expect(model.plans.map(\.id) == ["newer"])
        #expect(model.phase == .loaded)

        await loader.finish(first.start, with: [try plan("older", on: first.start)])
        await slow.value
        #expect(model.week == second)
        #expect(model.plans.map(\.id) == ["newer"])
        #expect(model.phase == .loaded)
    }

    /// The same guard covers errors: an old failure cannot replace the newer loaded week.
    @Test func aSlowFailureCannotReplaceTheLatestWeek() async throws {
        let loader = DelayedWeekLoader()
        let first = PlanWeek.containing(try #require(CalendarDate("2026-12-16")))
        let second = first.shifting(by: 1)
        let model = PlanWeekModel(week: first) { from, _ in try await loader.load(from) }

        let slow = Task { await model.load() }
        await loader.waitUntilStarted(first.start)
        model.show(second, today: nil)
        let fast = Task { await model.load() }
        await loader.waitUntilStarted(second.start)
        await loader.finish(second.start, with: [try plan("newer", on: second.start)])
        await fast.value

        await loader.fail(first.start, with: .invalidRequest("slow request"))
        await slow.value
        #expect(model.phase == .loaded)
        #expect(model.plans.map(\.id) == ["newer"])
    }
}

/// Holds every week request until the test finishes it, so request order is deterministic.
private actor DelayedWeekLoader {
    private var started: Set<CalendarDate> = []
    private var startWaiters: [CalendarDate: [CheckedContinuation<Void, Never>]] = [:]
    private var pending: [CalendarDate: CheckedContinuation<[Plan], any Error>] = [:]

    func load(_ from: CalendarDate) async throws -> [Plan] {
        started.insert(from)
        startWaiters.removeValue(forKey: from)?.forEach { $0.resume() }
        return try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<[Plan], any Error>) in
            pending[from] = continuation
        }
    }

    func waitUntilStarted(_ from: CalendarDate) async {
        guard !started.contains(from) else { return }
        await withCheckedContinuation { continuation in
            startWaiters[from, default: []].append(continuation)
        }
    }

    func finish(_ from: CalendarDate, with plans: [Plan]) {
        pending.removeValue(forKey: from)?.resume(returning: plans)
    }

    func fail(_ from: CalendarDate, with error: APIError) {
        pending.removeValue(forKey: from)?.resume(throwing: error)
    }
}

private func plan(_ id: String, on day: CalendarDate) throws -> Plan {
    let json = #"{"id":"\#(id)","client_request_id":null,"planned_on":"\#(day)","title":"\#(id)","notes":null,"status":"planned","session_id":null,"exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#
    return try MakarraJSON.decode(Plan.self, from: Data(json.utf8))
}
