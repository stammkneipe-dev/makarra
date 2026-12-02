import Foundation
import Observation

/// Loads what the stats overlay needs beyond the workout: each exercise's history for records, and
/// the week's sessions for the day dots. A failed request leaves its style out; nothing is sent.
@MainActor
@Observable
final class WorkoutShareModel {
    private(set) var stats: WorkoutShareStats
    let workout: StrengthWorkout

    @ObservationIgnored private let app: LoginState
    @ObservationIgnored private let now: @Sendable () -> Date

    /// One week of sessions fits easily; the week row only needs the days up to the workout.
    static let weekSessionLimit = 50
    /// Enough sessions back that an old best still counts.
    static let historyLimit = 100

    init(workout: StrengthWorkout, durationSeconds: Int?, app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.workout = workout
        self.app = app
        self.now = now
        stats = WorkoutShareStats(workout: workout, durationSeconds: durationSeconds)
    }

    func load() async {
        let ids = Array(Swift.Set(workout.exercises.filter { !ShareStats.strengthSets($0).isEmpty }.map(\.exerciseID)))
        async let histories = loadHistories(ids)
        async let sessions = try? app.send(.sessions(limit: Self.weekSessionLimit, before: workout.performedOn.adding(days: 1)))
        let (loadedHistories, loadedSessions) = await (histories, sessions)
        stats.records = ShareStats.records(workout, histories: loadedHistories)
        if let list = loadedSessions, let today = CalendarDate.today(now: now()) {
            stats.week = ShareStats.week(workout, sessions: list.sessions, target: target, today: today)
        }
    }

    private var target: Int? {
        if case .signedIn(let profile) = app.state { profile.weeklyStrengthTarget } else { nil }
    }

    private func loadHistories(_ ids: [String]) async -> [String: ExerciseHistory] {
        await withTaskGroup(of: (String, ExerciseHistory?).self) { group in
            for id in ids {
                group.addTask { [app] in (id, try? await app.send(.history(exerciseID: id, limit: Self.historyLimit))) }
            }
            var result: [String: ExerciseHistory] = [:]
            for await (id, history) in group {
                if let history { result[id] = history }
            }
            return result
        }
    }
}
