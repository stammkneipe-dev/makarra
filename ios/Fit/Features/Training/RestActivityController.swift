import ActivityKit
import Foundation

/// Mirrors the workout draft into the rest Live Activity. A nil draft ends it.
@MainActor
protocol RestActivityController {
    func sync(_ draft: WorkoutDraft?) async
}

/// One activity per workout: the first rest starts it, later changes update it, finishing or
/// discarding ends it. `staleDate` is the rest's end, so the widget can switch to "Pause vorbei"
/// even while the app is suspended.
struct SystemRestActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {
        let running = Activity<RestActivityAttributes>.activities
        guard let draft else {
            for activity in running {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
            return
        }
        let content = ActivityContent(state: draft.activityState, staleDate: draft.rest.endsAt)
        if let activity = running.first {
            await activity.update(content)
            for extra in running.dropFirst() {
                await extra.end(nil, dismissalPolicy: .immediate)
            }
        } else if draft.rest.endsAt != nil, ActivityAuthorizationInfo().areActivitiesEnabled {
            _ = try? Activity.request(attributes: RestActivityAttributes(title: draft.title), content: content, pushType: nil)
        }
    }
}

extension WorkoutDraft {
    var activityState: RestActivityAttributes.ContentState {
        let next = exercises.first { exercise in exercise.sets.contains { !$0.done } } ?? exercises.last
        let total = exercises.reduce(0) { count, exercise in count + exercise.sets.count }
        var seconds = 0
        if case .running(_, let length) = rest.state {
            seconds = Int(length)
        }
        return .init(
            exerciseName: next?.name ?? title,
            setsDone: doneSetCount,
            setsTotal: total,
            restEndsAt: rest.endsAt,
            restSeconds: seconds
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
        store.save(draft)
        await SystemRestActivity().sync(draft)
        await SystemRestNotifier().cancel()
    }
}
