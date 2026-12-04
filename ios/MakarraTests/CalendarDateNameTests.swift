import Foundation
import Testing
@testable import Makarra

/// The German day names in lists, titles, and Siri answers. `today` is Wednesday 2026-12-02 unless a
/// test says otherwise; that week runs Monday 2026-11-30 to Sunday 2026-12-06.
@Suite("CalendarDate names")
struct CalendarDateNameTests {
    private let today = CalendarDate(year: 2026, month: 12, day: 2)

    private func name(_ text: String, today: CalendarDate? = nil, _ style: CalendarDate.NameStyle = .abbreviated) throws -> String {
        try #require(CalendarDate(text)).name(style, today: today ?? self.today, locale: Locale(identifier: "de_DE"))
    }

    @Test func relativeDays() throws {
        #expect(try name("2026-12-02") == "Heute")
        #expect(try name("2026-12-01") == "Gestern")
        #expect(try name("2026-12-03") == "Morgen")
    }

    @Test func weekdayInsideTheCurrentWeek() throws {
        #expect(try name("2026-11-30") == "Montag")
        #expect(try name("2026-12-04") == "Freitag")
        #expect(try name("2026-12-06") == "Sonntag")
    }

    @Test func weekBoundaryFallsBackToTheDate() throws {
        #expect(try name("2026-11-29") == "So., 29. Nov.")
        #expect(try name("2026-12-07") == "Mo., 7. Dez.")
    }

    /// On a Monday, yesterday is Sunday of the last week: still "Gestern", not a date.
    @Test func gesternWinsAcrossTheWeekBoundary() throws {
        let monday = CalendarDate(year: 2026, month: 11, day: 30)
        #expect(try name("2026-11-29", today: monday) == "Gestern")
        #expect(try name("2026-11-28", today: monday) == "Sa., 28. Nov.")
    }

    @Test func yearOnlyOutsideTheCurrentYear() throws {
        #expect(try name("2026-05-04") == "Mo., 4. Mai")
        #expect(try name("2025-12-31") == "Mi., 31. Dez. 2025")
        #expect(try name("2027-01-12") == "Di., 12. Jan. 2027")
    }

    /// 2027-01-01 is a Friday in the ISO week that started on Monday 2026-12-28.
    @Test func yearBoundaryInsideOneWeek() throws {
        let newYear = CalendarDate(year: 2027, month: 1, day: 1)
        #expect(try name("2026-12-31", today: newYear) == "Gestern")
        #expect(try name("2026-12-28", today: newYear) == "Montag")
        #expect(try name("2026-12-27", today: newYear) == "So., 27. Dez. 2026")
    }

    @Test func germanMonthNames() throws {
        #expect(try name("2026-03-09") == "Mo., 9. März")
        #expect(try name("2026-06-01") == "Mo., 1. Juni")
        #expect(try name("2026-09-01") == "Di., 1. Sept.")
    }

    @Test func spokenStyleFitsASentence() throws {
        #expect(try name("2026-12-02", .spoken) == "heute")
        #expect(try name("2026-12-01", .spoken) == "gestern")
        #expect(try name("2026-11-30", .spoken) == "Montag")
        #expect(try name("2026-11-29", .spoken) == "Sonntag, 29. November")
        #expect(try name("2025-11-29", .spoken) == "Samstag, 29. November 2025")
    }

    @Test func withoutTodayTheYearIsAlwaysShown() throws {
        let date = try #require(CalendarDate("2026-12-02"))
        #expect(date.name(today: nil, locale: Locale(identifier: "de_DE")) == "Mi., 2. Dez. 2026")
    }

    @Test func todayComesFromBerlin() throws {
        // 2026-12-01 23:30 UTC is already 2026-12-02 in Berlin.
        let lateEvening = Date(timeIntervalSince1970: 1_796_167_800)
        #expect(try #require(CalendarDate("2026-12-02")).name(now: lateEvening, locale: Locale(identifier: "de_DE")) == "Heute")
    }

    @Test func descriptionStaysTheApiFormat() throws {
        #expect(try #require(CalendarDate("2026-12-02")).description == "2026-12-02")
    }
}
