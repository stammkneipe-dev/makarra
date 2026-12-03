import Foundation

/// What the watch shows of a phone-started workout (issue #69, phase 2b). The iPhone owns the
/// workout and computes everything with `WorkoutFlow`; the watch only renders this.
struct WatchSnapshot: Codable, Sendable, Equatable {
    /// The set "Erledigt" checks off: the next open set in workout order.
    struct NextSet: Codable, Sendable, Equatable {
        let target: SetTarget
        /// "A1 Bankdrücken" in a superset round, else just "Bankdrücken".
        let heading: String
        /// "Aufwärmen 1" or "Satz 2".
        let label: String
        let reps: Int
        let weightKg: Double?
        let warmup: Bool
        let cardio: Bool
    }

    let title: String
    /// Nil once every set is done.
    let next: NextSet?
    let restEndsAt: Date?
    let setsDone: Int
    let setsTotal: Int
}

/// Nothing running on the phone, or the running workout.
enum WatchContext: Codable, Sendable, Equatable {
    case idle
    case workout(WatchSnapshot)
}

/// One set of the phone's draft, by the ids the draft gave it.
struct SetTarget: Codable, Sendable, Equatable, Hashable {
    let exercise: UUID
    let set: UUID
}

/// A watch tap. The id makes a resend harmless; the phone also ignores a complete or edit of a set
/// that is already done.
struct WatchCommand: Codable, Sendable, Equatable {
    enum Action: Codable, Sendable, Equatable {
        case complete(SetTarget, reps: Int, weightKg: Double?)
        case edit(SetTarget, reps: Int, weightKg: Double?)
        case skipRest
    }

    let id: UUID
    let action: Action
}

/// The ids of recently applied commands, so a message that arrives twice (sendMessage and the
/// queued transferUserInfo fallback) applies once.
struct CommandLedger: Sendable {
    static let capacity = 64
    private var seen: [UUID] = []

    /// True the first time an id is seen.
    mutating func admit(_ id: UUID) -> Bool {
        guard !seen.contains(id) else { return false }
        seen.append(id)
        if seen.count > Self.capacity { seen.removeFirst(seen.count - Self.capacity) }
        return true
    }
}

/// The JSON both sides put into WatchConnectivity payloads.
enum WatchWire {
    static func encode(_ value: some Encodable) -> Data? {
        try? JSONEncoder().encode(value)
    }

    static func decode<Value: Decodable>(_ type: Value.Type, from data: Data) -> Value? {
        try? JSONDecoder().decode(type, from: data)
    }
}
