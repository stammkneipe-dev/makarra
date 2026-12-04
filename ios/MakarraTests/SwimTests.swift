import Foundation
import Testing
@testable import Makarra

private let german = Locale(identifier: "de_DE")

private func swimJSON(_ id: String, pool: String = "25", distance: String = "1500") -> String {
    #"{"id":"\#(id)","client_request_id":null,"performed_on":"2026-12-01","type":"swim","notes":null,"duration_min":40,"distance_m":\#(distance),"pool_length_m":\#(pool),"kcal":null,"created_at":"2026-12-01T00:00:00.000Z","updated_at":"2026-12-01T00:00:00.000Z"}"#
}

@Suite("Swim sessions (ADR-017)")
struct SwimTests {
    @Test func decodesASwimWithLaps() throws {
        guard case .swim(let swim) = try MakarraJSON.decode(Workout.self, from: Data(swimJSON("w1").utf8)) else {
            Issue.record("expected .swim")
            return
        }
        #expect(swim.durationMin == 40)
        #expect(swim.distanceM == 1500)
        #expect(swim.poolLengthM == 25)
        #expect(swim.laps == 60)
    }

    @Test func openWaterHasNoLaps() throws {
        guard case .swim(let swim) = try MakarraJSON.decode(Workout.self, from: Data(swimJSON("w2", pool: "null").utf8)) else {
            Issue.record("expected .swim")
            return
        }
        #expect(swim.laps == nil)
    }

    @Test func aMixedListKeepsSwimsAndRoundTrips() throws {
        let json = #"{"sessions":["# + swimJSON("w1") + "," + Fixture.bikeSession + "]}"
        let list = try MakarraJSON.decode(WorkoutList.self, from: Data(json.utf8))
        #expect(list.sessions.map(\.id) == ["w1", "0e7b2d55-3c8e-4f8f-8f3a-5b9c2d1e4f60"])
        let swim = try #require(list.sessions.first)
        let again = try MakarraJSON.decode(Workout.self, from: try MakarraJSON.encode(swim))
        #expect(again == swim)
    }

    @Test func paceIsMinutesPer100MetersLikeTheWorker() {
        #expect(LogFormat.pace(durationMin: 30, distanceM: 1500) == "2:00")
        #expect(LogFormat.pace(durationMin: 25, distanceM: 1200) == "2:05")
        #expect(LogFormat.pace(durationMin: 1, distanceM: 1000) == "0:06")
        #expect(LogFormat.pace(durationMin: 40, distanceM: nil) == nil)
        #expect(LogFormat.pace(durationMin: 40, distanceM: 0) == nil)
    }

    @Test func describesASwimWithOnlyTheFieldsItHas() throws {
        let workouts = try [swimJSON("a"), swimJSON("b", pool: "null", distance: "null")].map {
            try MakarraJSON.decode(Workout.self, from: Data($0.utf8))
        }
        let swims = workouts.swims
        #expect(swims.map { LogFormat.swim($0, locale: german) } == ["40 min · 1.500 m · 2:40 /100 m · 60 Bahnen", "40 min"])
        let thisWeek = try #require(CalendarDate("2026-11-30"))
        let nextWeek = try #require(CalendarDate("2026-12-07"))
        #expect(LogFormat.swimTotals(swims, weekStart: thisWeek) == (80, 1500))
        #expect(LogFormat.swimTotals(swims, weekStart: nextWeek) == (0, 0))
    }

    @Test func theSheetDefaultsToA25MeterPool() {
        #expect(SwimPool.allCases.map(\.lengthM) == [25, 50, nil])
        #expect(SwimPool.allCases.map(\.title) == ["25 m", "50 m", "Freiwasser"])
    }

    @Test func encodesTheSwimBody() throws {
        let day = try #require(CalendarDate("2026-12-01"))
        let endpoint = try Endpoint<Workout>.createSession(.swim(clientRequestID: "c-1", performedOn: day, notes: nil, durationMin: 40, distanceM: 1500, poolLengthM: nil, kcal: nil))
        let body = String(decoding: try #require(endpoint.body), as: UTF8.self)
        #expect(body == #"{"client_request_id":"c-1","distance_m":1500,"duration_min":40,"kcal":null,"notes":null,"performed_on":"2026-12-01","pool_length_m":null,"type":"swim"}"#)
    }

    @Test func weeksFromAWorkerBeforeSwimsStillDecode() throws {
        let old = #"{"target":3,"weeks":[{"week_start":"2026-11-30","week_end":"2026-12-06","strength_sessions":2,"bike_sessions":1,"met_target":false}]}"#
        let week = try #require(try MakarraJSON.decode(WeeksResponse.self, from: Data(old.utf8)).weeks.first)
        #expect(week.swimSessions == nil)
        let new = old.replacingOccurrences(of: #""met_target""#, with: #""swim_sessions":2,"swim_minutes":65,"swim_distance_m":1500,"met_target""#)
        let swum = try #require(try MakarraJSON.decode(WeeksResponse.self, from: Data(new.utf8)).weeks.first)
        #expect(swum.swimSessions == 2)
        #expect(swum.swimDistanceM == 1500)
    }

    @Test func aMixedListRequestAsksForSwims() {
        let all = Endpoint<WorkoutList>.sessions(limit: 30)
        #expect(all.query.contains(URLQueryItem(name: "include", value: "swim")))
        let rides = Endpoint<WorkoutList>.sessions(type: .bike)
        #expect(!rides.query.contains { $0.name == "include" })
    }
}
