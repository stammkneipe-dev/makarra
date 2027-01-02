import Foundation

/// `PATCH /api/sessions/:id` with exactly one field, so a date change never resends stale notes.
enum WorkoutChange: Encodable, Sendable, Equatable {
    case performedOn(CalendarDate)
    /// `nil` writes `null` and clears the notes.
    case notes(String?)

    private enum CodingKeys: String, CodingKey {
        case performedOn = "performed_on"
        case notes
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .performedOn(let date): try container.encode(date, forKey: .performedOn)
        case .notes(let notes): try container.encode(notes, forKey: .notes)
        }
    }
}

extension Endpoint where Response == Workout {
    static func updateSession(id: String, _ change: WorkoutChange) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "sessions", id], body: try MakarraJSON.encode(change))
    }
}

/// One entry of `exercise_order` on `PATCH /api/sessions/:id` (issue #92); `nil` writes `null`.
struct EntryOrder: Encodable, Sendable, Equatable {
    let id: String
    @Nullable var superset: Int?
}

private struct OrderChange: Encodable {
    let exerciseOrder: [EntryOrder]

    enum CodingKeys: String, CodingKey {
        case exerciseOrder = "exercise_order"
    }
}

extension Endpoint where Response == Workout {
    /// Every entry once, in the new order; the server renumbers the positions from 1.
    static func reorderSession(id: String, _ order: [EntryOrder]) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "sessions", id], body: try MakarraJSON.encode(OrderChange(exerciseOrder: order)))
    }
}

extension Endpoint where Response == WorkoutExercise {
    /// Appends the entry after the session's last one.
    static func addSessionExercise(sessionID: String, _ exercise: NewWorkoutExercise) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "sessions", sessionID, "exercises"], body: try MakarraJSON.encode(exercise))
    }
}

/// `PATCH /api/session-exercises/:id` with only `superset`; `nil` writes `null` and leaves the group.
private struct SupersetChange: Encodable {
    @Nullable var superset: Int?
}

extension Endpoint where Response == WorkoutExercise {
    static func setSuperset(entryID: String, _ number: Int?) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "session-exercises", entryID], body: try MakarraJSON.encode(SupersetChange(superset: number)))
    }
}

/// An explicit rating edit changes just that field. Omitting a rating keeps it; null clears it.
enum SetEffortChange: Encodable, Sendable {
    case type(SetType)
    case rpe(Double?)
    case rir(Int?)

    private enum CodingKeys: String, CodingKey {
        case type = "set_type"
        case rpe
        case rir
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .type(let value): try container.encode(value, forKey: .type)
        case .rpe(let value): try container.encode(value, forKey: .rpe)
        case .rir(let value): try container.encode(value, forKey: .rir)
        }
    }
}

extension Endpoint where Response == SetEntry {
    static func updateEffort(id: String, _ change: SetEffortChange) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "sets", id], body: try MakarraJSON.encode(change))
    }

    /// Appends the set after the entry's last one.
    static func appendSet(entryID: String, _ set: NewSet, warmup: Bool = false) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "session-exercises", entryID, "sets"], body: try MakarraJSON.encode(SetWrite(set: set, warmup: warmup)))
    }

    /// Sends every field of the set's kind and its role; the set number stays.
    static func updateSet(id: String, _ set: NewSet, warmup: Bool) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "sets", id], body: try MakarraJSON.encode(SetWrite(set: set, warmup: warmup)))
    }
}

extension Endpoint where Response == Deleted {
    static func deleteSessionExercise(id: String) -> Self { Endpoint(.delete, ["api", "session-exercises", id]) }
    static func deleteSet(id: String) -> Self { Endpoint(.delete, ["api", "sets", id]) }
}
