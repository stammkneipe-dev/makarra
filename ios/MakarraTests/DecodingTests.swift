import Foundation
import Testing
@testable import Makarra

@Suite("Decoding every schema the app reads")
struct DecodingTests {
    private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
        try MakarraJSON.decode(type, from: json.utf8Data)
    }

    @Test func strengthSessionDecodesToTheStrengthCase() throws {
        let session = try decode(Workout.self, Fixture.strengthSession)
        guard case .strength(let strength) = session else {
            Issue.record("expected .strength, got \(session)")
            return
        }
        #expect(strength.id == "6b1f0c2e-1d4b-4b8a-9a51-0d6c7f3e2a11")
        #expect(strength.clientRequestID == "bot-2026-11-28-1")
        #expect(strength.performedOn == CalendarDate(year: 2026, month: 11, day: 28))
        #expect(strength.notes == nil)
        let exercise = try #require(strength.exercises.first)
        #expect(exercise.exerciseName == "Barbell Bench Press - Medium Grip")
        #expect(exercise.notes == "pause reps")
        #expect(exercise.sets.map(\.weightKg) == [80, 82.5])
        #expect(exercise.sets.map(\.setNumber) == [1, 2])
        #expect(strength.createdAt == Date(timeIntervalSince1970: 1_795_885_331.418))
    }

    @Test func bikeSessionDecodesToTheBikeCase() throws {
        let session = try decode(Workout.self, Fixture.bikeSession)
        guard case .bike(let bike) = session else {
            Issue.record("expected .bike, got \(session)")
            return
        }
        #expect(bike.durationMin == 62)
        #expect(bike.distanceKm == 28.4)
        #expect(bike.kcal == nil)
        #expect(bike.clientRequestID == nil)
        #expect(bike.notes == "Zwift, Watopia")
        #expect(session.performedOn.description == "2026-11-29")
        #expect(bike.createdAt == Date(timeIntervalSince1970: 1_795_940_142))
    }

    @Test func bikeSessionWithoutOptionalFieldsDecodes() throws {
        guard case .bike(let bike) = try decode(Workout.self, Fixture.bikeSessionMinimal) else {
            Issue.record("expected .bike")
            return
        }
        #expect(bike.distanceKm == nil)
        #expect(bike.kcal == nil)
        #expect(bike.clientRequestID == nil)
    }

    @Test func sessionListKeepsOrderAndKinds() throws {
        let list = try decode(WorkoutList.self, Fixture.sessionList)
        #expect(list.sessions.map(\.id) == ["6b1f0c2e-1d4b-4b8a-9a51-0d6c7f3e2a11", "0e7b2d55-3c8e-4f8f-8f3a-5b9c2d1e4f60"])
    }

    @Test func sessionRoundTripsThroughItsDiscriminator() throws {
        for json in [Fixture.strengthSession, Fixture.bikeSession] {
            let session = try decode(Workout.self, json)
            let again = try decode(Workout.self, String(decoding: try MakarraJSON.encode(session), as: UTF8.self))
            #expect(again == session)
        }
    }

    @Test func timestampsKeepEveryMillisecond() throws {
        for millis in 0..<1000 {
            let padded = String(repeating: "0", count: 3 - String(millis).count) + String(millis)
            let text = "2026-11-30T08:15:42.\(padded)Z"
            let date = try #require(Timestamp.parse(text))
            #expect(Timestamp.format(date) == text)
        }
        #expect(Timestamp.parse("2026-11-30T08:15:42Z").map(Timestamp.format) == "2026-11-30T08:15:42.000Z")
        #expect(Timestamp.parse("2026-11-30T08:15:42.Z") == nil)
    }

    @Test func progressionNoHistory() throws {
        let response = try decode(ProgressionResponse.self, Fixture.progressionNoHistory)
        #expect(response.exerciseID == "Barbell_Squat")
        #expect(response.suggestion == .noHistory(sets: 3, reps: 8))
    }

    @Test func progressionAddWeight() throws {
        let response = try decode(ProgressionResponse.self, Fixture.progressionAddWeight)
        #expect(response.suggestion == .addWeight(weightKg: 102.5, reps: 8, sets: 3))
    }

    @Test func progressionAddReps() throws {
        let response = try decode(ProgressionResponse.self, Fixture.progressionAddReps)
        #expect(response.suggestion == .addReps(weightKg: 100, targets: [
            .init(setNumber: 1, reps: 12), .init(setNumber: 2, reps: 11), .init(setNumber: 3, reps: 10),
        ]))
    }

    @Test func progressionRepeat() throws {
        let response = try decode(ProgressionResponse.self, Fixture.progressionRepeat)
        #expect(response.suggestion == .repeat(sets: [
            .init(setNumber: 1, reps: 8, weightKg: 100), .init(setNumber: 2, reps: 6, weightKg: 105),
        ]))
        #expect(response.suggestion.kind == .repeat)
    }

    @Test func everyProgressionKindHasAFixture() throws {
        let fixtures = [Fixture.progressionNoHistory, Fixture.progressionAddWeight, Fixture.progressionAddReps, Fixture.progressionRepeat]
        let kinds = try fixtures.map { try decode(ProgressionResponse.self, $0).suggestion.kind }
        #expect(Set(kinds) == Set(Progression.Kind.allCases))
    }

    @Test func trendWithNullSlope() throws {
        let trend = try decode(TrendResponse.self, Fixture.trendNullSlope)
        #expect(trend.slopeKgPerWeek == nil)
        #expect(trend.deltaKg == nil)
        #expect(trend.windowDeltaKg == 0)
        #expect(trend.points.count == 1)
        #expect(trend.latest?.weightKg == 84.2)
        #expect(trend.from.description == "2026-06-01")
    }

    @Test func trendWithNoPoints() throws {
        let trend = try decode(TrendResponse.self, Fixture.trendEmpty)
        #expect(trend.points.isEmpty)
        #expect(trend.latest == nil)
        #expect(trend.windowDeltaKg == nil)
    }

    @Test func trendWithSlope() throws {
        let trend = try decode(TrendResponse.self, Fixture.trendWithSlope)
        #expect(trend.slopeKgPerWeek == -0.4)
        #expect(trend.deltaKg == -0.8)
        #expect(trend.points.first?.notes == "morning")
    }

    @Test(arguments: [
        (Fixture.errorValidation, ErrorBody.Code.validation),
        (Fixture.errorConflict, .conflict),
        (Fixture.errorUnauthorized, .unauthorized),
        (Fixture.errorNotFound, .notFound),
        (Fixture.errorInternal, .internal),
    ])
    func errorBodyDecodesEveryCode(json: String, code: ErrorBody.Code) throws {
        #expect(try decode(ErrorBody.self, json).error.code == code)
    }

    @Test func errorBodyDetails() throws {
        let validation = try decode(ErrorBody.self, Fixture.errorValidation)
        #expect(validation.error.details?.issues == [.init(path: "duration_min", message: "Not allowed on a strength session.")])
        let conflict = try decode(ErrorBody.self, Fixture.errorConflict)
        #expect(conflict.error.details?.id == "bw-1")
        #expect(conflict.error.details?.reason == "duplicate_date")
        #expect(conflict.error.details?.issues == nil)
        #expect(try decode(ErrorBody.self, Fixture.errorUnauthorized).error.details == nil)
    }

    @Test func exerciseListWithGlobalAndCustomRows() throws {
        let list = try decode(ExerciseList.self, Fixture.exerciseList)
        #expect(list.exercises.map(\.kind) == [.strength, .bike, .strength])
        #expect(list.exercises[0].userID == nil)
        #expect(list.exercises[0].videoURL == "https://www.youtube.com/watch?v=example")
        #expect(list.exercises[2].userID == "u-1")
        #expect(list.exercises[1].muscleGroup == "cardio")
    }

    @Test func bodyweightList() throws {
        let list = try decode(BodyweightList.self, Fixture.bodyweightList)
        #expect(list.entries.map(\.weightKg) == [84.2, 85])
        #expect(list.entries[1].notes == "morning")
        #expect(list.entries[0].measuredOn.description == "2026-11-30")
    }

    @Test func profileWithAndWithoutLatestBodyweight() throws {
        let profile = try decode(Profile.self, Fixture.profile)
        #expect(profile.heightCm == 183)
        #expect(profile.latestBodyweight == .init(measuredOn: try #require(CalendarDate("2026-11-30")), weightKg: 84.2))
        let fresh = try decode(Profile.self, Fixture.profileFresh)
        #expect(fresh.heightCm == nil)
        #expect(fresh.latestBodyweight == nil)
        #expect(fresh.weeklyStrengthTarget == 3)
    }

    @Test func tokenListAndCreatedToken() throws {
        let list = try decode(TokenList.self, Fixture.tokenList)
        #expect(list.tokens.map(\.isRevoked) == [false, true])
        #expect(list.tokens[1].lastUsedAt == nil)
        let created = try decode(ApiTokenCreated.self, Fixture.tokenCreated)
        #expect(created.info.name == "iPad")
        #expect(created.token.hasPrefix("ft_"))
        #expect(created.info.kind == nil)
        #expect(created.info.expiresAt == nil)
        #expect(!created.info.isExpired(at: .distantFuture))
    }

    @Test func talosTokenPreservesItsKindAndExpiry() throws {
        let json = #"{"id":"t-3","name":"MCP","created_at":"2026-12-01T00:00:00.000Z","last_used_at":null,"revoked_at":null,"kind":"talos","expires_at":"2027-12-01T00:00:00.000Z"}"#
        let token = try decode(ApiTokenInfo.self, json)
        #expect(token.kind == .talos)
        let expiry = try #require(token.expiresAt)
        #expect(!token.isExpired(at: token.createdAt))
        #expect(token.isExpired(at: expiry))
        #expect(token.isExpired(at: expiry.addingTimeInterval(1)))
    }

    @Test func newerTokenKindsDoNotBreakTheList() throws {
        let json = #"{"tokens":[{"id":"t-4","name":"Future","created_at":"2026-12-01T00:00:00.000Z","last_used_at":null,"revoked_at":null,"kind":"future","expires_at":null}]}"#
        let list = try decode(TokenList.self, json)
        #expect(list.tokens.first?.kind == .unknown)
        #expect(list.tokens.first?.expiresAt == nil)
    }

    @Test func weeksResponse() throws {
        let weeks = try decode(WeeksResponse.self, Fixture.weeks)
        #expect(weeks.target == 3)
        #expect(weeks.weeks.map(\.metTarget) == [true, false, false])
        #expect(weeks.weeks.last?.weekEnd.description == "2026-12-06")
    }

    @Test func progressionOverviewWithAndWithoutFirstBest() throws {
        let overview = try decode(ProgressionOverview.self, Fixture.progressionOverview)
        #expect(overview.exercises.map(\.id) == ["barbell-bench-press-medium-grip", "pullups"])
        let bench = try #require(overview.exercises.first)
        #expect(bench.displayName == "Bankdrücken mit Langhantel, mittlerer Griff")
        #expect(bench.lastPerformedOn.description == "2026-12-01")
        #expect(bench.firstBestInWindow == LiftSummary(weightKg: 60, reps: 8))
        #expect(bench.suggestion.kind == .addReps)
        let pullups = try #require(overview.exercises.last)
        #expect(pullups.displayName == "Pullups")
        #expect(pullups.firstBestInWindow == nil)
        #expect(pullups.sessionsInWindow == 1)
    }

    @Test func progressionOverviewRejectsAMissingFirstBest() {
        let missing = Fixture.progressionOverview.replacingOccurrences(of: #""first_best_in_window": null, "#, with: "")
        #expect(throws: MalformedPayload.self) { try decode(ProgressionOverview.self, missing) }
    }

    @Test func personalBestWithAndWithoutSets() throws {
        let best = try decode(PersonalBest.self, Fixture.personalBest)
        #expect(best.bestWeight?.weightKg == 110)
        #expect(best.bestReps?.reps == 20)
        #expect(best.bestEpley?.epley1RM == 126.67)
        #expect(best.bestEpley?.set.sessionID == "s-2")
        let empty = try decode(PersonalBest.self, Fixture.personalBestEmpty)
        #expect(empty.bestWeight == nil && empty.bestReps == nil && empty.bestEpley == nil)
    }

    @Test func historyDeletedHealthAuthConfig() throws {
        #expect(try decode(ExerciseHistory.self, Fixture.history).entries.first?.sets.first?.reps == 8)
        #expect(try decode(Deleted.self, Fixture.deleted).id == "bw-1")
        _ = try decode(Health.self, Fixture.health)
        #expect(try decode(AuthConfig.self, Fixture.authConfig).providers.first?.displayName == "Cloudflare Access")
    }
}

extension DecodingTests {
    @Test func muscleVolumeDecodesAndSkipsUnknownMuscles() throws {
        let volume = try MakarraJSON.decode(MuscleVolumeResponse.self, from: Data(muscleVolumeJSON.utf8))
        #expect(volume.summary.first?.averageSets == 9.5)
        #expect(!volume.summary.contains { $0.muscle.rawValue == "neck" })
        #expect(volume.weeks.last?.unassignedSets == 2)
    }
}
