import Foundation

/// The countdown of the workout: the pause after a completed set, or a cardio interval that runs
/// once it is checked off. It stores only its end date, so it stays right while the app is in the
/// background or the phone is locked. Both end with the same cues, notification, and Live Activity.
struct RestTimer: Codable, Sendable, Equatable {
    enum State: Codable, Sendable, Equatable {
        case idle
        case running(endsAt: Date, total: TimeInterval)
        /// A cardio interval. A separate case, so drafts saved before cardio still decode.
        case interval(endsAt: Date, total: TimeInterval)
    }

    private(set) var state: State = .idle

    var endsAt: Date? {
        switch state {
        case .idle: nil
        case .running(let end, _), .interval(let end, _): end
        }
    }

    /// Length of the running countdown, 0 when idle.
    var total: TimeInterval {
        switch state {
        case .idle: 0
        case .running(_, let total), .interval(_, let total): total
        }
    }

    var isInterval: Bool {
        if case .interval = state { true } else { false }
    }

    /// Starts a cardio interval; it replaces a running rest. A zero length means no countdown.
    mutating func startInterval(seconds: Int, now: Date) {
        guard seconds > 0 else {
            state = .idle
            return
        }
        let total = TimeInterval(seconds)
        state = .interval(endsAt: now.addingTimeInterval(total), total: total)
    }

    /// A zero rest means no pause. A new start replaces a running one.
    mutating func start(seconds: Int, now: Date) {
        guard seconds > 0 else {
            state = .idle
            return
        }
        let total = TimeInterval(seconds)
        state = .running(endsAt: now.addingTimeInterval(total), total: total)
    }

    mutating func skip() {
        state = .idle
    }

    /// Seconds left, or nil when no rest is running or it has run out.
    func remaining(at now: Date) -> TimeInterval? {
        guard let endsAt else { return nil }
        let left = endsAt.timeIntervalSince(now)
        return left > 0 ? left : nil
    }
}
