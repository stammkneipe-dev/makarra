import Foundation
import Observation

/// Week stats and the progression of one trained exercise. A failed request leaves its section out.
@MainActor
@Observable
final class KraftStatsModel {
    private(set) var weeks: WeeksResponse?
    private(set) var trained: [KraftStats.TrainedExercise] = []
    private(set) var selectedID: String?
    private(set) var points: [KraftStats.ProgressPoint] = []
    private(set) var suggestion: Progression?
    private(set) var best: PersonalBest?

    @ObservationIgnored private let app: LoginState

    init(app: LoginState) {
        self.app = app
    }

    func load() async {
        async let weeksResult = result(.weeks(8))
        async let sessionsResult = result(.sessions(limit: 50, type: .strength))
        let (loadedWeeks, loadedSessions) = await (weeksResult, sessionsResult)
        if case .success(let value) = loadedWeeks { weeks = value }
        if case .success(let list) = loadedSessions {
            trained = KraftStats.trainedExercises(list.sessions)
        }
        let keep = selectedID.flatMap { id in trained.contains { $0.id == id } ? id : nil }
        if let id = keep ?? trained.first?.id {
            await select(id)
        }
    }

    func select(_ id: String) async {
        selectedID = id
        async let historyResult = result(.history(exerciseID: id, limit: 12))
        async let progressionResult = result(.progression(exerciseID: id))
        async let bestResult = result(.personalBest(exerciseID: id))
        let (history, progression, personalBest) = await (historyResult, progressionResult, bestResult)
        guard selectedID == id else { return }
        points = (try? history.get()).map { KraftStats.progressPoints($0) } ?? []
        suggestion = (try? progression.get())?.suggestion
        best = try? personalBest.get()
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}
