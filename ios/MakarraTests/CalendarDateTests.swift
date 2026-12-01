import Foundation
import Testing
@testable import Makarra

@Suite("CalendarDate")
struct CalendarDateTests {
    @Test(arguments: ["2026-11-30", "2024-02-29", "2000-02-29", "0001-01-01", "9999-12-31"])
    func realDatesRoundTrip(text: String) throws {
        let date = try #require(CalendarDate(text))
        #expect(date.description == text)
    }

    @Test(arguments: ["2026-02-29", "1900-02-29", "2026-04-31", "2026-13-01", "2026-00-10", "2026-11-00",
                      "2026-1-30", "26-11-30", "2026-11-30 ", "+026-11-30", "２０２６-11-30", "2026/11/30"])
    func impossibleOrMisshapenDatesAreRejected(text: String) {
        #expect(CalendarDate(text) == nil)
    }

    @Test func ordersByCalendar() throws {
        let dates = try ["2026-12-01", "2026-11-30", "2025-12-31"].map { try #require(CalendarDate($0)) }
        #expect(dates.sorted().map(\.description) == ["2025-12-31", "2026-11-30", "2026-12-01"])
    }
}
