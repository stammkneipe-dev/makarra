import ActivityKit
import AppIntents
import Foundation

/// The rest countdown and the set stopwatch on the lock screen and in the Dynamic Island. The
/// system counts down from `restEndsAt` and up from `stopwatchStartedAt` itself, so the app sends
/// no updates while either runs and needs no push service.
struct RestActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable, Sendable {
        /// The exercise with the next open set, or the last one when every set is done.
        var exerciseName: String
        var setsDone: Int
        var setsTotal: Int
        /// Nil once the rest is skipped or over.
        var restEndsAt: Date?
        var restSeconds: Int
        /// True while a cardio interval counts down instead of a rest.
        var interval: Bool
        /// "B1" when the next open set belongs to a superset (ADR-012). Optional, so a running
        /// activity from before supersets still decodes after an update.
        var nextLabel: String?
        /// Set while a time or cardio set runs on the stopwatch (issue #93). Optional, so a running
        /// activity from before still decodes after an update.
        var stopwatchStartedAt: Date?
        /// The planned seconds of that set, nil without a target.
        var stopwatchTargetS: Int?

        var restStartsAt: Date? {
            restEndsAt.map { $0.addingTimeInterval(-TimeInterval(restSeconds)) }
        }

        /// The range a counting-up timer text needs; it stops at ten hours, the API's longest set.
        var stopwatchRange: ClosedRange<Date>? {
            stopwatchStartedAt.map { $0...$0.addingTimeInterval(Self.stopwatchLimit) }
        }

        static let stopwatchLimit: TimeInterval = 36_000
    }

    var title: String
}

/// "Überspringen" on the lock screen. A LiveActivityIntent runs in the app process, so the app
/// installs the handler at launch; the widget extension only needs the type to draw the button.
struct SkipRestIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Pause überspringen"

    init() {}

    func perform() async throws -> some IntentResult {
        await RestSkip.run()
        return .result()
    }
}

@MainActor
enum RestSkip {
    static var handler: (@MainActor @Sendable () async -> Void)?

    static func run() async {
        await handler?()
    }
}
