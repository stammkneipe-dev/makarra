import Foundation
import Testing
@testable import Makarra

@Suite("Strava")
struct StravaTests {
    private let berlin = TimeZone(identifier: "Europe/Berlin") ?? .gmt

    private func date(
        _ year: Int,
        _ month: Int,
        _ day: Int,
        _ hour: Int,
        _ minute: Int
    ) -> Date? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = berlin
        return calendar.date(
            from: DateComponents(
                year: year,
                month: month,
                day: day,
                hour: hour,
                minute: minute
            )
        )
    }

    @Test func decodesTheConnectionState() throws {
        let json = #"""
        {"enabled":true,"connected":false,"connected_at":null,"scope":null}
        """#
        let connection = try MakarraJSON.decode(StravaConnection.self, from: Data(json.utf8))

        #expect(connection == StravaConnection(enabled: true, connected: false, connectedAt: nil, scope: nil))
    }

    @Test func decodesAReadyPreview() throws {
        let json = #"""
        {"preview":{"status":"ready","summary":{"sport":"WeightTraining","title":"Krafttraining",
        "start":{"local":"2026-12-21T18:30","utc_offset_s":3600,"utc":"2026-12-21T17:30:00.000Z"},
        "elapsed_s":2520,"distance_m":null}}}
        """#
        let response = try MakarraJSON.decode(StravaPreviewResponse.self, from: Data(json.utf8))

        #expect(response.preview.status == .ready)
        #expect(response.preview.summary?.elapsedS == 2520)
        #expect(response.preview.summary?.start.utc == "2026-12-21T17:30:00.000Z")
    }

    @Test func encodesOnlyTheConfirmedFields() throws {
        let request = StravaExportRequest(
            sessionID: "s1",
            start: StravaStartInput(local: "2026-12-21T18:30", utcOffsetS: 3600),
            elapsedS: 2520,
            visibility: .onlyMe
        )
        let data = try MakarraJSON.encode(request)
        let object = try #require(
            JSONSerialization.jsonObject(with: data) as? [String: Any]
        )

        #expect(Set(object.keys) == ["session_id", "start", "elapsed_s", "visibility"])
        #expect(object["visibility"] as? String == "only_me")
        let start = try #require(object["start"] as? [String: Any])
        #expect(start["utc_offset_s"] as? Int == 3600)
    }

    @Test func endpointsKeepTheContractPaths() {
        #expect(Endpoint<StravaConnection>.stravaConnection.path == ["api", "strava", "connection"])
        #expect(Endpoint<StravaDisconnected>.stravaDisconnect.method == .delete)
        #expect(
            Endpoint<StravaExportResponse>.stravaExportRecord(sessionID: "a b").path
                == ["api", "strava", "exports", "a b"]
        )
    }

    @Test func draftKeepsTheWallClockAndTheZoneOffset() throws {
        let start = try #require(date(2026, 12, 21, 18, 30))
        let draft = StravaExportDraft(
            performedOn: try #require(CalendarDate("2026-12-21")),
            start: start,
            elapsedMinutes: "42",
            timeZone: berlin
        )

        #expect(draft.localStart == "2026-12-21T18:30")
        #expect(draft.utcOffsetSeconds == 3600)
        #expect(draft.elapsedSeconds == 2520)
        #expect(draft.startInput.utcOffsetS == 3600)
    }

    @Test func draftUsesTheSummerOffset() throws {
        let start = try #require(date(2026, 7, 21, 18, 30))
        let draft = StravaExportDraft(
            performedOn: try #require(CalendarDate("2026-07-21")),
            start: start,
            elapsedMinutes: "60",
            timeZone: berlin
        )

        #expect(draft.localStart == "2026-07-21T18:30")
        #expect(draft.utcOffsetSeconds == 7200)
    }

    @Test func draftSendsNoDurationWhenEmptyOrInvalid() throws {
        let start = try #require(date(2026, 12, 21, 18, 30))
        let empty = StravaExportDraft(
            performedOn: try #require(CalendarDate("2026-12-21")),
            start: start,
            elapsedMinutes: "",
            timeZone: berlin
        )
        let invalid = StravaExportDraft(
            performedOn: try #require(CalendarDate("2026-12-21")),
            start: start,
            elapsedMinutes: "-5",
            timeZone: berlin
        )

        #expect(empty.elapsedSeconds == nil)
        #expect(invalid.elapsedSeconds == nil)
    }
}
