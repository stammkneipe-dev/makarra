import Foundation
import Testing
@testable import Makarra

/// Issue #123: without a plan for today the start actions sit above the stats.
struct KraftLayoutTests {
    private func plan() throws -> Plan {
        let json = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-08","title":"A","notes":null,"status":"planned","session_id":null,"exercises":[],"created_at":"2026-12-01T08:00:00.000Z","updated_at":"2026-12-01T08:00:00.000Z"}"#
        return try MakarraJSON.decode(Plan.self, from: Data(json.utf8))
    }

    private func run(_ status: String) throws -> ProgramRun {
        let json = activeRunJSON.replacingOccurrences(of: #""status":"active""#, with: #""status":"\#(status)""#)
        return try MakarraJSON.decode(ProgramRun.self, from: Data(json.utf8))
    }

    @Test func emptyTodayWithoutRunGoesFirst() {
        #expect(KraftLayout.todayFirst(today: [], run: nil))
    }

    @Test func aPlanForTodayComesBeforeTheProgram() throws {
        let today = [try plan()]
        #expect(KraftLayout.todayFirst(today: today, run: nil))
        #expect(KraftLayout.todayFirst(today: today, run: try run("active")))
    }

    @Test func anActiveRunKeepsItsCardAsTheStart() throws {
        #expect(!KraftLayout.todayFirst(today: [], run: try run("active")))
    }

    @Test func aFinishedRunDoesNotHideTheActions() throws {
        #expect(KraftLayout.todayFirst(today: [], run: try run("completed")))
    }
}
