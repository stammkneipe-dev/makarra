import Foundation
import Observation

/// Week stats, this week's training days, and the progression of every recently trained exercise.
/// A failed request leaves its section out.
@MainActor
@Observable
final class KraftStatsModel {
    private(set) var weeks: WeeksResponse?
    /// The row for the current Berlin ISO week. Nil when a cached response only has older weeks,
    /// so the ring never reports last week's result as this week (finding #30).
    private(set) var currentWeek: WeekStat?
    private(set) var weekDays: [KraftStats.WeekDay] = []
    private(set) var progress: [ExerciseProgress] = []
    /// A first load without any week answer yet. A refresh keeps the loaded content and stays false.
    private(set) var isLoading = false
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
        let cold = weeks == nil
        if cold { isLoading = true }
        defer { if cold { isLoading = false } }
        guard let today = CalendarDate.today(now: now()) else { return }
        // A year, so the heatmap is a real calendar; the week chart shows the last eight.
        async let weeksResult = result(.weeks(52))
        async let sessionsResult = result(.sessions(limit: Self.weekSessionLimit))
        async let progressResult = result(.progressionOverview(weeks: 8))
        async let plansResult = result(.plans(from: today.isoWeekStart, to: today.isoWeekStart.adding(days: 6) ?? today))
        async let musclesLoaded: Void = muscles.load()
        let (loadedWeeks, loadedSessions, loadedProgress, loadedPlans, _) = await (weeksResult, sessionsResult, progressResult, plansResult, musclesLoaded)
        if case .success(let value) = loadedWeeks {
            weeks = value
            currentWeek = Self.currentWeek(in: value.weeks, today: today)
        }
        if case .success(let list) = loadedSessions {
            // Without the plans the row still shows what was trained.
            let plans = (try? loadedPlans.get().plans) ?? []
            weekDays = KraftStats.weekDays(list.sessions, planned: plans, today: today)
        }
        if case .success(let overview) = loadedProgress { progress = overview.exercises }
    }

    /// The week row whose Monday is the current Berlin ISO week; a cached older row is not this
    /// week even when it is the last element of the response.
    static func currentWeek(in weeks: [WeekStat], today: CalendarDate) -> WeekStat? {
        let monday = today.isoWeekStart
        return weeks.last { $0.weekStart == monday }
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
