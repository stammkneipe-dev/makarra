import Foundation

/// `GET /api/plan-editing`: what this Worker supports of the plan-editing contract. A Worker
/// without the route answers 404 and the app keeps today's actions.
struct PlanEditing: Codable, Sendable, Equatable {
    let version: Int
    let start: Bool
    let cancel: Bool
    let move: Bool
    let editExercises: Bool
    let seriesPreview: Bool
    let seriesApply: Bool
    /// `week_start` on a series change: this week only, the source stays. Additive, so an
    /// earlier contract's answer reads false.
    @OrAbsent var weekScope: Bool = false
    let revision: String

    enum CodingKeys: String, CodingKey {
        case version, start, cancel, move, revision
        case editExercises = "edit_exercises"
        case seriesPreview = "series_preview"
        case seriesApply = "series_apply"
        case weekScope = "week_scope"
    }
}

struct PlanEditingEnvelope: Codable, Sendable, Equatable {
    let planEditing: PlanEditing?

    enum CodingKeys: String, CodingKey {
        case planEditing = "plan_editing"
    }
}

extension Endpoint where Response == PlanEditingEnvelope {
    static var planEditing: Self { Endpoint(.get, ["api", "plan-editing"]) }
}

/// `PATCH /api/plans/:id` of the plan-editing contract: a day, a replaced exercise list, or both,
/// each guarded by the revision the app read.
struct PlanEditBody: Encodable, Sendable, Equatable {
    var plannedOn: CalendarDate?
    var expectedUpdatedAt: Date?
    var exercises: [NewTargetExercise]?

    enum CodingKeys: String, CodingKey {
        case plannedOn = "planned_on"
        case expectedUpdatedAt = "expected_updated_at"
        case exercises
    }
}

/// `POST /api/plans/:id/cancel`: the started_at the app read from its start answer. A mismatch
/// is a `409` the app does not retry, so an old discard never unlocks a newer session.
struct PlanCancelBody: Encodable, Sendable, Equatable {
    let expectedStartedAt: Date

    enum CodingKeys: String, CodingKey {
        case expectedStartedAt = "expected_started_at"
    }
}

extension Endpoint where Response == Plan {
    /// Marks the unit started on the server; a started unit cannot be moved, edited or deleted.
    static func startPlan(id: String) -> Self {
        Endpoint(.post, ["api", "plans", id, "start"])
    }

    /// Clears the start mark again when the workout is discarded.
    static func cancelPlan(id: String, expectedStartedAt: Date) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "plans", id, "cancel"], body: try MakarraJSON.encode(PlanCancelBody(expectedStartedAt: expectedStartedAt)))
    }

    static func updatePlanEdits(id: String, _ body: PlanEditBody) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "plans", id], body: try MakarraJSON.encode(body))
    }
}
