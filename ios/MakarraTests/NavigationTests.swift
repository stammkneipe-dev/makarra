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
}
