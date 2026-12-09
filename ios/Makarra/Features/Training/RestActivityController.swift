import ActivityKit
import Foundation
import OSLog

/// Mirrors the workout draft into the rest Live Activity. A nil draft ends it.
@MainActor
protocol RestActivityController {
    func sync(_ draft: WorkoutDraft?) async
}

/// One activity per workout: the first rest or stopwatch starts it (docs/ios/plan.md: it shows
/// while a rest runs), later changes update it, finishing or discarding ends it. `staleDate` is
/// the rest's end, so the widget can switch to "Pause vorbei" even while the app is suspended; a
/// running stopwatch never goes stale.
struct SystemRestActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {
        let running = Activity<RestActivityAttributes>.activities
        guard let draft else {
            for activity in running {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
            return
        }
        let content = ActivityContent(state: draft.activityState, staleDate: draft.stopwatch == nil ? draft.rest.endsAt : nil)
        if let activity = running.first {
            await activity.update(content)
            for extra in running.dropFirst() {
                await extra.end(nil, dismissalPolicy: .immediate)
            }
        } else if draft.rest.endsAt != nil || draft.stopwatch != nil {
            guard ActivityAuthorizationInfo().areActivitiesEnabled else {
                return Self.log.info("Live Activities are off for Makarra")
            }
            do {
                _ = try Activity.request(attributes: RestActivityAttributes(title: draft.title), content: content, pushType: nil)
            } catch {
                // In the background the request fails ("visibility"); `TrainingModel.becameActive`
                // asks again. No alert: the in-app rest bar shows the same countdown.
                Self.log.error("Live Activity request failed: \(String(describing: error), privacy: .public)")
            }
        }
    }

    private static let log = Logger(subsystem: AppIdentifiers.app, category: "liveactivity")
}

extension WorkoutDraft {
    var activityState: RestActivityAttributes.ContentState {
        let timed = stopwatch.flatMap { running in exercises.first { $0.id == running.exerciseID } }
        let next = timed ?? nextOpenExercise ?? exercises.last
        let total = exercises.reduce(0) { count, exercise in count + exercise.sets.count }
        return .init(
            exerciseName: next?.name ?? title,
            setsDone: doneSetCount,
            setsTotal: total,
            restEndsAt: rest.endsAt,
            restSeconds: Int(rest.total),
            interval: rest.isInterval,
            nextLabel: timed == nil ? nextLabel : nil,
            stopwatchStartedAt: stopwatch?.startedAt,
            stopwatchTargetS: stopwatch?.targetS
        )
    }
}

/// Where the lock-screen skip lands. With the Kraft tab alive it goes through its model; after a
/// cold launch by the intent it edits the saved draft, which the model loads when it appears.
@MainActor
enum LiveTraining {
    static weak var model: TrainingModel?

    static func skipRest() async {
        if let model {
            await model.skipRest()
            return
        }
        let store = FileDraftStore()
        guard var draft = store.load() else { return }
        draft.rest.skip()
        // No model to show a warning; the next edit in the app writes the draft again.
        try? store.save(draft)
        await SystemRestActivity().sync(draft)
        await SystemRestNotifier().cancel()
    }
}
