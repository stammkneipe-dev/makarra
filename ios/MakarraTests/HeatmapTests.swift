import Foundation
import Testing
import UIKit
@testable import Makarra

@Suite("Training heatmap and monthly recap")
struct HeatmapTests {
    private let de = Locale(identifier: "de_DE")

    private func day(
        _ date: String,
        sessions: Int = 1,
        strength: Int = 1,
        bike: Int = 0,
        swim: Int = 0,
        minutes: Int = 0
    ) throws -> TrainingDay {
        let level = min(4, sessions)
        let json = #"{"performed_on":"\#(date)","sessions":\#(sessions),"strength_sessions":\#(strength),"bike_sessions":\#(bike),"swim_sessions":\#(swim),"minutes":\#(minutes),"distance_m":0,"level":\#(level)}"#
        return try MakarraJSON.decode(TrainingDay.self, from: Data(json.utf8))
    }

    @Test func fillsTheCalendarWithRestDays() throws {
        let weeks = KraftStats.heatWeeks(
            days: [try day("2026-12-02")],
            from: try #require(CalendarDate("2026-11-30")),
            to: try #require(CalendarDate("2026-12-06"))
        )
        #expect(weeks.count == 1)
        #expect(weeks[0].days.map { $0?.date.description } == [
            "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06",
        ])
        #expect(weeks[0].days[2]?.sessions == 1)
        #expect(weeks[0].days[0]?.level == 0)
    }

    @Test func padsTheFirstAndLastWeekToMondayAndSunday() throws {
        let weeks = KraftStats.heatWeeks(
            days: [],
            from: try #require(CalendarDate("2026-12-02")),
            to: try #require(CalendarDate("2026-12-08"))
        )
        #expect(weeks.count == 2)
        #expect(weeks[0].days[0] == nil)
        #expect(weeks[0].days[2]?.date.description == "2026-12-02")
        #expect(weeks[1].days[0]?.date.description == "2026-12-07")
        #expect(weeks[1].days[1]?.date.description == "2026-12-08")
        #expect(weeks[1].days[2] == nil)
    }

    @Test func marksEachMonthWhereItStarts() throws {
        let weeks = KraftStats.heatWeeks(
            days: [],
            from: try #require(CalendarDate("2026-11-30")),
            to: try #require(CalendarDate("2026-12-13"))
        )
        #expect(KraftStats.heatMonths(weeks, locale: de).map(\.name) == [KraftStats.monthName(11, de), KraftStats.monthName(12, de)])
        #expect(KraftStats.monthName(12, de).hasPrefix("Dez"))
        #expect(KraftStats.monthTitle(try #require(CalendarDate("2026-12-02")), de) == "Dezember 2026")
    }

    @Test func countsTheMonthAndItsLongestStreak() throws {
        let days = [
            try day("2026-12-01"),
            try day("2026-12-02"),
            try day("2026-12-04", sessions: 2, strength: 0, bike: 2, minutes: 60),
            try day("2026-11-30"),
        ]
        let recap = MonthlyRecap.from(days: days, month: try #require(CalendarDate("2026-12-01")))
        #expect(recap.sessions == 4)
        #expect(recap.activeDays == 3)
        #expect(recap.strength == 2)
        #expect(recap.bike == 2)
        #expect(recap.minutes == 60)
        #expect(recap.longestStreak == 2)
        #expect(recap.title(de) == "Dezember 2026")
        #expect(recap.heatWeeks(days).flatMap(\.days).compactMap(\.self).count == 31)
    }

    @Test func decodesAMissingDaysListAsEmpty() throws {
        let response = try MakarraJSON.decode(WeeksResponse.self, from: Data(Fixture.weeks.utf8))
        #expect(response.days.isEmpty)
        #expect(response.milestones.isEmpty)
    }
}

@Suite("Monthly recap share")
struct MonthlyRecapShareTests {
    @Test(arguments: ShareFormat.allCases)
    func everyBlockStaysInTheSafeZone(format: ShareFormat) {
        let layout = MonthlyRecapLayout(canvas: format.size)
        #expect(layout.safeRect == ShareSafeZone.rect(in: format.size))
        let frames = [
            ("title", layout.titleFrame), ("sessions", layout.sessionsFrame),
            ("stats", layout.statsFrame), ("heatmap", layout.heatmapFrame), ("lockup", layout.lockupFrame),
        ]
        for (name, frame) in frames {
            #expect(layout.safeRect.contains(frame), "\(format) \(name)")
        }
        #expect(layout.titleFrame.maxY <= layout.sessionsFrame.minY)
        #expect(layout.sessionsFrame.maxY <= layout.statsFrame.minY)
        #expect(layout.statsFrame.maxY <= layout.heatmapFrame.minY)
        #expect(layout.heatmapFrame.maxY <= layout.lockupFrame.minY)
    }

    @Test(arguments: [(ShareFormat.story, 1080.0, 1920.0), (.feed, 1080, 1350)])
    @MainActor
    func exportHasTheFormatsPixelSize(format: ShareFormat, width: Double, height: Double) throws {
        let recap = MonthlyRecap.from(days: [], month: try #require(CalendarDate("2026-12-01")))
        let image = try #require(ShareExport.render(recap: recap, days: [], format: format))
        #expect(image.size == CGSize(width: width, height: height))
        let decoded = try #require(UIImage(data: image.png)?.cgImage)
        #expect(Double(decoded.width) == width)
    }
}
