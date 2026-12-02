import Foundation
import Testing
@testable import Makarra

@Suite("Malformed payloads throw MalformedPayload, never crash")
struct MalformedPayloadTests {
    private func failure<T: Decodable>(_ type: T.Type, _ json: String) -> MalformedPayload? {
        do {
            _ = try MakarraJSON.decode(type, from: json.utf8Data)
            return nil
        } catch {
            return error
        }
    }

    private func replacing(_ json: String, _ target: String, with replacement: String) throws -> String {
        let range = try #require(json.range(of: target), "fixture does not contain \(target)")
        return json.replacingCharacters(in: range, with: replacement)
    }

    @Test func bytesThatAreNotJSON() {
        let error = failure(Workout.self, "{\"id\": ")
        #expect(error?.reason == .notJSON)
        #expect(failure(Workout.self, "<html>502 Bad Gateway</html>")?.reason == .notJSON)
        #expect(failure(Workout.self, "")?.reason == .notJSON)
    }

    @Test func unknownSessionType() throws {
        let json = try replacing(Fixture.bikeSession, #""type": "bike""#, with: #""type": "run""#)
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .invalidValue)
        #expect(error.path == "type")
    }

    @Test func sessionWithoutType() throws {
        let json = try replacing(Fixture.bikeSession, #""type": "bike","#, with: "")
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "type")
    }

    @Test func strengthSessionWithoutExercises() throws {
        // A bike-shaped body tagged strength: illegal by the contract, so it must not decode.
        let json = try replacing(Fixture.bikeSession, #""type": "bike""#, with: #""type": "strength""#)
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "exercises")
    }

    @Test func bikeSessionWithoutDuration() throws {
        let json = try replacing(Fixture.bikeSession, #""duration_min": 62,"#, with: "")
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "duration_min")
    }

    @Test func requiredNullableKeyMissing() throws {
        // `notes` is required and nullable: absent is a contract break, not a null.
        let json = try replacing(Fixture.bikeSession, #""notes": "Zwift, Watopia","#, with: "")
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "notes")
    }

    @Test func nullWhereTheContractForbidsIt() throws {
        let json = try replacing(Fixture.bikeSession, #""duration_min": 62"#, with: #""duration_min": null"#)
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .unexpectedNull)
        #expect(error.path == "duration_min")
    }

    @Test func listsSkipKindsNewerThanTheApp() throws {
        let exercises = try replacing(Fixture.exerciseList, #""kind": "bike""#, with: #""kind": "swim""#)
        let catalog = try MakarraJSON.decode(ExerciseList.self, from: exercises.utf8Data)
        #expect(catalog.exercises.map(\.id) == ["Barbell_Squat", "c-1"])

        let sessions = try replacing(Fixture.sessionList, #""type": "bike""#, with: #""type": "run""#)
        let list = try MakarraJSON.decode(WorkoutList.self, from: sessions.utf8Data)
        let all = try MakarraJSON.decode(WorkoutList.self, from: Fixture.sessionList.utf8Data)
        #expect(list.sessions.count == all.sessions.count - 1)
        #expect(!list.sessions.contains { if case .bike = $0 { true } else { false } })
    }

    @Test func aKnownKindThatIsMalformedStillFailsTheList() throws {
        let json = try replacing(Fixture.exerciseList, #""muscle_group": "legs","#, with: "")
        let error = try #require(failure(ExerciseList.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "exercises[0].muscle_group")
    }

    @Test func wrongTypeDeepInsideAList() throws {
        let json = try replacing(Fixture.sessionList, #""weight_kg": 82.5"#, with: #""weight_kg": "82.5""#)
        let error = try #require(failure(WorkoutList.self, json))
        #expect(error.reason == .wrongType)
        #expect(error.path == "sessions[0].exercises[0].sets[1].weight_kg")
    }

    @Test func fractionalIntegerIsRejected() throws {
        let json = try replacing(Fixture.bikeSession, #""duration_min": 62"#, with: #""duration_min": 62.5"#)
        #expect(failure(Workout.self, json) != nil)
    }

    @Test(arguments: ["2026-02-30", "2026-11-3", "30.11.2026", "2026-11-30T00:00:00Z", ""])
    func impossibleCalendarDate(date: String) throws {
        let json = try replacing(Fixture.bikeSession, #""performed_on": "2026-11-29""#, with: "\"performed_on\": \"\(date)\"")
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .invalidValue)
        #expect(error.path == "performed_on")
    }

    @Test func timestampThatIsNotISO8601() throws {
        let json = try replacing(Fixture.bikeSession, #""created_at": "2026-11-29T08:15:42Z""#, with: #""created_at": "yesterday""#)
        let error = try #require(failure(Workout.self, json))
        #expect(error.reason == .invalidValue)
        #expect(error.path == "created_at")
    }

    @Test func unknownProgressionKind() throws {
        let json = try replacing(Fixture.progressionNoHistory, #""no_history""#, with: #""deload""#)
        let error = try #require(failure(ProgressionResponse.self, json))
        #expect(error.reason == .invalidValue)
        #expect(error.path == "suggestion.kind")
    }

    @Test func progressionMissingItsPayload() throws {
        let json = try replacing(Fixture.progressionAddWeight, #""weight_kg": 102.5, "#, with: "")
        let error = try #require(failure(ProgressionResponse.self, json))
        #expect(error.reason == .missingKey)
        #expect(error.path == "suggestion.weight_kg")
    }

    @Test func unknownErrorCode() throws {
        let json = try replacing(Fixture.errorInternal, #""internal""#, with: #""teapot""#)
        let error = try #require(failure(ErrorBody.self, json))
        #expect(error.reason == .invalidValue)
        #expect(error.path == "error.code")
    }

    @Test func trueLiteralRejectsFalse() throws {
        let json = try replacing(Fixture.deleted, "true", with: "false")
        #expect(failure(Deleted.self, json)?.path == "deleted")
    }

    @Test func listWhereAnObjectIsExpected() {
        let error = failure(TrendResponse.self, "[]")
        #expect(error?.reason == .wrongType)
        #expect(error?.path == "")
    }

    @Test func everyTruncationOfEveryFixtureFailsCleanly() {
        let fixtures: [(String, (Data) throws(MalformedPayload) -> Void)] = [
            (Fixture.sessionList, { data throws(MalformedPayload) in _ = try MakarraJSON.decode(WorkoutList.self, from: data) }),
            (Fixture.progressionAddReps, { data throws(MalformedPayload) in _ = try MakarraJSON.decode(ProgressionResponse.self, from: data) }),
            (Fixture.trendWithSlope, { data throws(MalformedPayload) in _ = try MakarraJSON.decode(TrendResponse.self, from: data) }),
            (Fixture.errorValidation, { data throws(MalformedPayload) in _ = try MakarraJSON.decode(ErrorBody.self, from: data) }),
        ]
        for (json, decode) in fixtures {
            let bytes = Array(json.utf8)
            var failures = 0
            for length in 0..<bytes.count {
                do {
                    try decode(Data(bytes[..<length]))
                } catch {
                    failures += 1
                }
            }
            // A prefix can only parse once the closing brace is in; trailing whitespace aside, none do.
            #expect(failures == bytes.count, "a truncated payload decoded")
        }
    }
}
