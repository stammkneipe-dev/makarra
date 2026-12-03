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
    /// The draft's id; the watch's Health workout belongs to it (phase 2c). Optional, so snapshots
    /// of the 2b phone still decode.
    var clientRequestID: String? = nil
    var recorder: HealthRecorder? = nil
    /// How the workout before this one ended. The phone repeats it, so a watch that missed the
    /// `.ended` context while out of reach still saves or discards the right Health workout.
    var ended: WatchEnding? = nil
}

/// Who writes the workout to Apple Health, chosen once when the workout starts (ADR-014).
enum HealthRecorder: String, Codable, Sendable, Equatable {
    /// Health workouts are not connected on the phone.
    case off
    /// The phone's own workout session, or the export after it.
    case phone
    /// The watch's primary session, mirrored to the phone.
    case watch
}

/// How the phone ended a workout. The watch saves its Health workout only on `.saved`, which the
/// phone sends after `POST /api/sessions` succeeded.
struct WatchEnding: Codable, Sendable, Equatable {
    enum Outcome: String, Codable, Sendable, Equatable {
        case saved
        case discarded
    }

    let clientRequestID: String
    let outcome: Outcome
    /// "Training beenden" on the phone; the Health workout ends here, however late the watch hears.
    let at: Date
}

/// `HKMetadataKeySyncVersion` per writer. Every Makarra workout carries its `client_request_id` as
/// `HKMetadataKeySyncIdentifier`, so saving the same workout again replaces it instead of adding one.
enum WorkoutSyncVersion {
    static let phone = 1
    static let watch = 2
}

/// Nothing running on the phone, or the running workout.
enum WatchContext: Codable, Sendable, Equatable {
    case idle
    case workout(WatchSnapshot)
    /// Like idle, plus how the last workout ended, so a watch that recorded it can save or discard.
    case ended(WatchEnding)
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
