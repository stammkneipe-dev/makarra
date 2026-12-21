import Foundation

/// Whether a day shows nothing at all: no strength plan and no endurance unit. The two lists
/// render in separate sections, so both must be empty before an empty state speaks.
func dayIsEmpty(strengthCount: Int, enduranceCount: Int) -> Bool {
    strengthCount == 0 && enduranceCount == 0
}

/// Loads one week of endurance plans for Plan and Heute. Read-only: the app never writes them.
/// Only the latest load may write `plans`, so a slow answer cannot win over a newer week.
@MainActor
@Observable
final class EnduranceModel {
    private(set) var plans: [EndurancePlan] = []
    private(set) var error: APIError?

    @ObservationIgnored private let fetch: (CalendarDate, CalendarDate) async throws -> [EndurancePlan]
    /// Counts loads; a result is applied only when it still belongs to the newest one.
    @ObservationIgnored private var generation = 0

    init(fetch: @escaping (CalendarDate, CalendarDate) async throws -> [EndurancePlan]) {
        self.fetch = fetch
    }

    convenience init(app: LoginState) {
        self.init { from, to in
            try await app.send(.endurancePlans(from: from, to: to)).endurancePlans
        }
    }

    func plans(on day: CalendarDate) -> [EndurancePlan] {
        plans.filter { $0.plannedOn == day }
    }

    func count(on day: CalendarDate) -> Int {
        plans(on: day).count
    }

    func load(from: CalendarDate, to: CalendarDate) async {
        generation += 1
        let request = generation
        do {
            let loaded = try await fetch(from, to)
            guard request == generation else { return }
            plans = loaded
            error = nil
        } catch let error as APIError {
            guard request == generation else { return }
            self.error = error
        } catch {
            guard request == generation else { return }
            self.error = .invalidRequest(error.localizedDescription)
        }
    }
}
