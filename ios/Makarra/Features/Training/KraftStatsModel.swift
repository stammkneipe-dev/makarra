import Foundation
import Observation

/// Week stats, this week's training days, and the progression of every recently trained exercise.
/// A failed request leaves its section out.
@MainActor
@Observable
final class KraftStatsModel {
    private(set) var weeks: WeeksResponse?
    private(set) var weekDays: [KraftStats.WeekDay] = []
    private(set) var progress: [ExerciseProgress] = []
    let muscles: MuscleVolumeModel

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let now: @Sendable () -> Date

    /// Enough for every session of one week; the list is newest first.
    static let weekSessionLimit = 50

    init(app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.app = app
        self.now = now
        muscles = MuscleVolumeModel(app: app)
    }

    func load() async {
        guard let today = CalendarDate.today(now: now()) else { return }
        async let weeksResult = result(.weeks(8))
        async let sessionsResult = result(.sessions(limit: Self.weekSessionLimit))
        async let progressResult = result(.progressionOverview(weeks: 8))
        async let musclesLoaded: Void = muscles.load()
        let (loadedWeeks, loadedSessions, loadedProgress, _) = await (weeksResult, sessionsResult, progressResult, musclesLoaded)
        if case .success(let value) = loadedWeeks { weeks = value }
        if case .success(let list) = loadedSessions {
            weekDays = KraftStats.weekDays(list.sessions, today: today)
        }
        if case .success(let overview) = loadedProgress { progress = overview.exercises }
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}

/// The chart and best set of one exercise, for the detail pushed from the progression list.
@MainActor
@Observable
final class ExerciseProgressModel {
    private(set) var points: [KraftStats.ProgressPoint] = []
    private(set) var best: PersonalBest?
    private(set) var loaded = false

    @ObservationIgnored private let app: LoginState
    @ObservationIgnored let exerciseID: String

    init(app: LoginState, exerciseID: String) {
        self.app = app
        self.exerciseID = exerciseID
    }

    func load() async {
        async let historyResult = try? app.send(.history(exerciseID: exerciseID, limit: 12))
        async let bestResult = try? app.send(.personalBest(exerciseID: exerciseID))
        let (history, personalBest) = await (historyResult, bestResult)
        points = history.map { KraftStats.progressPoints($0) } ?? []
        best = personalBest
        loaded = true
    }
}
