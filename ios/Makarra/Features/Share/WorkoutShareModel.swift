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
    /// Enough sessions back that an old best still counts; the server's all-time best guards the
    /// edge where even that window can miss an older record (finding #50).
    static let historyLimit = ShareStats.historyLimit

    init(workout: StrengthWorkout, durationSeconds: Int?, app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.workout = workout
        self.app = app
        self.now = now
        stats = WorkoutShareStats(workout: workout, durationSeconds: durationSeconds)
    }

    func load() async {
        let ids = Array(Swift.Set(workout.exercises.filter { !ShareStats.strengthSets($0).isEmpty }.map(\.exerciseID)))
        async let context = loadContexts(ids)
        async let sessions = try? app.send(.sessions(limit: Self.weekSessionLimit, before: workout.performedOn.adding(days: 1)))
        let (loaded, loadedSessions) = await (context, sessions)
        stats.records = ShareStats.records(workout, histories: loaded.histories, allTimeBests: loaded.bests)
        if let list = loadedSessions, let today = CalendarDate.today(now: now()) {
            stats.week = ShareStats.week(workout, sessions: list.sessions, target: target, today: today)
        }
    }

    private var target: Int? {
        app.profile?.weeklyStrengthTarget
    }

    private func loadContexts(_ ids: [String]) async -> (histories: [String: ExerciseHistory], bests: [String: PersonalBest]) {
        await withTaskGroup(of: (String, ExerciseHistory?, PersonalBest?).self) { group in
            for id in ids {
                group.addTask { [app] in
                    async let history = try? app.send(.history(exerciseID: id, limit: Self.historyLimit))
                    async let best = try? app.send(.personalBest(exerciseID: id))
                    let (loadedHistory, loadedBest) = await (history, best)
                    return (id, loadedHistory, loadedBest)
                }
            }
            var histories: [String: ExerciseHistory] = [:]
            var bests: [String: PersonalBest] = [:]
            for await (id, history, best) in group {
                if let history { histories[id] = history }
                if let best { bests[id] = best }
            }
            return (histories, bests)
        }
    }
}
