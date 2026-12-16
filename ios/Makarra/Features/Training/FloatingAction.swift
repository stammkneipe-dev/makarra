import Foundation

/// What the floating button under the live workout does (issue #227). It walks the sets in
/// `WorkoutFlow` order, like the watch, and only finishes once no set is open, so a stray tap
/// mid-workout checks off a set instead of ending the training.
enum FloatingAction: Equatable, Sendable {
    /// Checks off the next open rep set. `label` is "Bankdrücken · Satz 2" or "Rudern · B1".
    case completeNext(SetTarget, label: String)
    /// The next open set is a time or cardio set: start its stopwatch.
    case startStopwatch(SetTarget, label: String)
    /// A stopwatch runs: stop it, which checks its set off.
    case stopStopwatch
    /// Every set is done: "Training beenden", behind a confirmation.
    case finish
    /// Nothing open and nothing to save, as in an empty workout or one with only warm-ups.
    case none
}

/// The one set the list marks while the bar acts on it (#310): the next open set in flow order, or
/// the set whose stopwatch runs. `next` is "Als Nächstes", `running` is "Läuft".
struct SetHighlight: Equatable {
    enum Status: Equatable {
        case next
        case running
    }

    let target: SetTarget
    let status: Status

    /// The status for `exerciseID`/`setID`, nil for every other set.
    func status(exerciseID: UUID, setID: UUID) -> Status? {
        target.exercise == exerciseID && target.set == setID ? status : nil
    }
}

extension WorkoutDraft {
    /// What the bar does, as the set it does it on. Nil for `.finish` and `.none`, where no set is
    /// marked.
    var setHighlight: SetHighlight? {
        switch floatingAction {
        case .completeNext(let target, _), .startStopwatch(let target, _):
            SetHighlight(target: target, status: .next)
        case .stopStopwatch:
            stopwatch.map { SetHighlight(target: SetTarget(exercise: $0.exerciseID, set: $0.setID), status: .running) }
        case .finish, .none:
            nil
        }
    }

    var floatingAction: FloatingAction {
        if stopwatch != nil { return .stopStopwatch }
        guard let path = nextOpenPath else { return canFinish ? .finish : .none }
        let exercise = exercises[path.exercise]
        let set = exercise.sets[path.set]
        let target = SetTarget(exercise: exercise.id, set: set.id)
        // A cardio set is "Intervall 2" in its row, so the button names it the same way.
        let setName = set.cardio == nil
            ? exercise.label(of: set, letter: letter(of: exercise))
            : String(localized: "Intervall \(path.set + 1)")
        let label = String(localized: "\(exercise.name) · \(setName)")
        return set.usesStopwatch ? .startStopwatch(target, label: label) : .completeNext(target, label: label)
    }

    /// Sets not yet checked off, warm-ups included, for "Noch 3 Sätze offen".
    var openSetCount: Int {
        exercises.reduce(0) { count, exercise in count + exercise.sets.filter { !$0.done }.count }
    }
}
