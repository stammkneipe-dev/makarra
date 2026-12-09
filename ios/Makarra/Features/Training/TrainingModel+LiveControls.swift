import Foundation

/// The floating button of the live workout (issue #227). Kept apart from the model's lifetime and
/// watch wiring so both evolve without touching each other.
extension TrainingModel {
    /// Runs what the button showed, through the same calls as the set rows, so rest, Live
    /// Activity, and watch follow as if the set's own check was tapped. A tap the draft has moved
    /// past (a double tap, a watch tap in between) does nothing rather than act on another set or
    /// uncheck the one just done. `.finish` is left to the view, which asks first.
    func perform(_ action: FloatingAction) async {
        guard let current = draft, current.floatingAction == action else { return }
        switch action {
        case .completeNext(let target, _):
            await toggleSet(exerciseID: target.exercise, setID: target.set)
        case .startStopwatch(let target, _):
            await startStopwatch(exerciseID: target.exercise, setID: target.set)
        case .stopStopwatch:
            await stopStopwatch()
        case .finish, .none:
            return
        }
    }
}
