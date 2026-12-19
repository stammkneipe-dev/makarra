import Foundation

/// What the watch shows of a phone-started workout (issue #69, phase 2b). The iPhone owns the
/// workout and computes everything with `WorkoutFlow`; the watch renders this, plus the commands
/// the phone has not confirmed yet, played forward along `steps`.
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
        /// True on a time set (ADR-016). Optional, so snapshots of an older phone still decode.
        var timed: Bool? = nil
        /// The planned seconds of a time or cardio set.
        var targetS: Int? = nil

        /// "Start" runs the stopwatch on the phone instead of checking the set off.
        var usesStopwatch: Bool { cardio || timed == true }
    }

    /// One open set in workout order and what checking it off starts, assuming every set before
    /// it was checked off first.
    struct Step: Codable, Sendable, Equatable {
        var set: NextSet
        let after: AfterSet
    }

    let title: String
    /// Nil once every set is done.
    var next: NextSet?
    var restEndsAt: Date?
    var setsDone: Int
    let setsTotal: Int
    /// The draft's id; the watch's Health workout belongs to it (phase 2c). Optional, so snapshots
    /// of the 2b phone still decode.
    var clientRequestID: String? = nil
    var recorder: HealthRecorder? = nil
    /// How the workout before this one ended. The phone repeats it, so a watch that missed the
    /// `.ended` context while out of reach still saves or discards the right Health workout.
    var ended: WatchEnding? = nil
    /// Every open set from `next` on, so a watch whose commands go unanswered keeps going on its
    /// own and the phone catches up later.
    var steps: [Step]? = nil
    /// Ids of the commands the phone applied most recently. The watch replays the others.
    var applied: [UUID]? = nil
    /// The running stopwatch of a time or cardio set (issue #93); "Stopp" on the watch is a
    /// `.complete` of its target.
    var stopwatch: WatchStopwatch? = nil
    /// Done sets without warm-ups, as `WorkoutDraft.canFinish` counts them; nil from a phone that
    /// cannot finish from the watch, which then keeps "Training beenden" off (#223).
    var workSetsDone: Int? = nil
    /// True while the phone saves this workout, so the watch keeps showing the save even after the
    /// phone confirmed its finish command.
    var finishing: Bool? = nil
    /// Increases with every context the phone sends for this workout; a late message or
    /// application context with an older value is ignored (#19).
    var revision: Int? = nil
    /// The phone's POST of this finish failed for good; the watch stops showing the save and can
    /// retry, never staying "saving" on a stale snapshot (#19).
    var finishFailed: Bool? = nil

    /// "Training beenden" on the watch: a phone that can take it, and a done work set.
    var canFinish: Bool { clientRequestID != nil && (workSetsDone ?? 0) > 0 }
}

/// A stopwatch running on the phone, as the watch counts it up.
struct WatchStopwatch: Codable, Sendable, Equatable {
    let target: SetTarget
    let heading: String
    let startedAt: Date
    let targetS: Int?

    /// When the target is reached; the watch buzzes there once.
    var targetAt: Date? { targetS.map { startedAt.addingTimeInterval(TimeInterval($0)) } }

    /// "0:30" for a target, as the watch shows it.
    static func clock(_ seconds: Int) -> String {
        let clamped = max(0, seconds)
        let rest = clamped % 60
        return "\(clamped / 60):" + (rest < 10 ? "0\(rest)" : "\(rest)")
    }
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

/// What the recording watch did with a workout's ending; sent back so the phone stops repeating
/// it and falls back to its own export when the watch save failed (#6, #7).
enum WatchEndingResult: String, Codable, Sendable, Equatable {
    case saved
    case saveFailed
    case discarded
}

/// Bounds `POST /api/sessions` accepts, shared by the watch and phone so neither offers a value
/// the Worker rejects (#11). Reps are 1–100 and weight 0–500 kg.
enum SetLimits {
    static let reps = 1...100
    static let weightKg = 0.0...500.0

    static func reps(_ value: Int) -> Int {
        min(max(value, reps.lowerBound), reps.upperBound)
    }

    static func weightKg(_ value: Double) -> Double {
        min(max(value, weightKg.lowerBound), weightKg.upperBound)
    }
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
/// that is already done. The watch sends every command the phone has not confirmed as one JSON
/// array, oldest first, so a late or repeated delivery can neither reorder nor double them.
struct WatchCommand: Codable, Sendable, Equatable {
    enum Action: Codable, Sendable, Equatable {
        case complete(SetTarget, reps: Int, weightKg: Double?)
        case edit(SetTarget, reps: Int, weightKg: Double?)
        case skipRest
        /// "Training beenden" on the watch, for the draft with this `clientRequestID` only (#223).
        case finish(workout: String)
        /// The watch bound its Health session to this draft, so the phone may pick it as recorder (#24).
        case recording(workout: String)
        /// The recording watch processed an ending: saved, failed to save, or discarded it (#6, #7).
        case endingResult(workout: String, result: WatchEndingResult)

        /// True for an edit of `target`; a later complete or edit of the same set carries newer values.
        func edits(_ target: SetTarget) -> Bool {
            if case .edit(let edited, _, _) = self { edited == target } else { false }
        }
    }

    let id: UUID
    let action: Action
    /// The tap on the watch. A replayed complete starts its rest from here, not from its arrival.
    var sentAt: Date? = nil
    /// The sending watch's app version, so the phone can name it in its diagnostics; nil from an
    /// older watch, and ignored by one.
    var appVersion: String? = nil
}

/// The ids of recently applied commands, so a message that arrives twice (sendMessage and the
/// queued transferUserInfo fallback, or a replayed batch) applies once. The phone sends them back
/// in `WatchSnapshot.applied`.
struct CommandLedger: Sendable {
    /// More than a long workout's unconfirmed taps, so a replayed batch never outlives its ids.
    static let capacity = 128
    private var seen: [UUID] = []

    func contains(_ id: UUID) -> Bool {
        seen.contains(id)
    }

    /// True the first time an id is seen.
    mutating func admit(_ id: UUID) -> Bool {
        guard !seen.contains(id) else { return false }
        seen.append(id)
        if seen.count > Self.capacity { seen.removeFirst(seen.count - Self.capacity) }
        return true
    }

    /// The remembered ids, oldest first.
    var ids: [UUID] { seen }
}

extension WatchSnapshot.NextSet {
    func with(reps: Int, weightKg: Double?) -> Self {
        .init(target: target, heading: heading, label: label, reps: reps, weightKg: weightKg, warmup: warmup, cardio: cardio, timed: timed, targetS: targetS)
    }
}

extension AfterSet {
    /// When the countdown started at `start` ends, as `RestTimer` counts it; nil for no countdown.
    func countdownEnd(from start: Date) -> Date? {
        switch self {
        case .rest(let seconds), .interval(let seconds): seconds > 0 ? start.addingTimeInterval(TimeInterval(seconds)) : nil
        case .next: nil
        }
    }
}

extension WatchSnapshot {
    /// The snapshot after `commands`, tapped on the watch but not yet confirmed by the phone,
    /// played forward along `steps` by the rules the phone applies. Without steps (a 2b phone)
    /// only edits of the shown set apply; a complete waits for the phone. A stopwatch started or
    /// stopped here counts from its tap, as the phone will when the commands arrive.
    func playing(_ commands: [WatchCommand]) -> WatchSnapshot {
        guard !commands.isEmpty else { return self }
        var steps = self.steps ?? []
        var out = self
        var index = 0
        var current = next
        for command in commands {
            let at = command.sentAt ?? .distantPast
            switch command.action {
            case .complete(let target, _, let weightKg):
                guard let set = current, set.target == target, index < steps.count else {
                    // Stopp on a stopwatch the phone started off the shown set: it ends there.
                    if out.stopwatch?.target == target { out.stopwatch = nil }
                    continue
                }
                // A time or cardio set: the first tap starts its stopwatch, the next stops it.
                if set.usesStopwatch, out.stopwatch?.target != target {
                    out.stopwatch = WatchStopwatch(target: target, heading: set.heading, startedAt: at, targetS: set.targetS)
                    out.restEndsAt = nil
                    continue
                }
                out.stopwatch = nil
                out.restEndsAt = steps[index].after.countdownEnd(from: at)
                out.setsDone += 1
                if !set.warmup, let done = out.workSetsDone { out.workSetsDone = done + 1 }
                // Mirror the phone's seeding: the next open work set takes this set's load, so a
                // later tap on a blank field does not send nil and revert it to bodyweight (#14).
                let lifted = weightKg ?? set.weightKg
                if !set.warmup, !set.cardio, let lifted,
                   let next = steps[(index + 1)...].firstIndex(where: {
                       $0.set.target.exercise == target.exercise && !$0.set.warmup && !$0.set.cardio && $0.set.weightKg == nil
                   }) {
                    steps[next].set = steps[next].set.with(reps: steps[next].set.reps, weightKg: lifted)
                }
                index += 1
                current = index < steps.count ? steps[index].set : nil
            case .edit(let target, let reps, let weightKg):
                guard let set = current, set.target == target, !set.usesStopwatch else { continue }
                current = set.with(reps: reps, weightKg: weightKg ?? set.weightKg)
                // Keep the shown step in sync so a later complete carries the edited load.
                if index < steps.count { steps[index].set = current ?? set }
            case .skipRest:
                guard let end = out.restEndsAt, end > at, !steps.isEmpty else { continue }
                out.restEndsAt = nil
            case .finish, .recording, .endingResult:
                // Changes nothing to play forward; the watch shows the save instead.
                continue
            }
        }
        out.next = current
        if self.steps != nil { out.steps = Array(steps.dropFirst(index)) }
        return out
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

    /// The watch's batch of unconfirmed commands, or the single command a 2b watch sends.
    static func commands(from data: Data) -> [WatchCommand]? {
        decode([WatchCommand].self, from: data) ?? decode(WatchCommand.self, from: data).map { [$0] }
    }
}
