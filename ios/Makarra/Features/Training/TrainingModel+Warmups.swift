import Foundation

/// Warm-up, superset, and order actions of the live workout's exercise menu and set rows (ADR-009).
extension TrainingModel {
    func suggestWarmups(exerciseID: UUID) {
        edit { $0.suggestWarmups(exerciseID: exerciseID) }
    }

    func addWarmupSet(exerciseID: UUID) {
        edit { $0.addWarmupSet(exerciseID: exerciseID) }
    }

    func setRest(_ seconds: Int, exerciseID: UUID) {
        edit { $0.setRest(seconds, exerciseID: exerciseID) }
    }

    func toggleWarmup(exerciseID: UUID, setID: UUID) {
        edit { $0.toggleWarmup(exerciseID: exerciseID, setID: setID) }
    }

    /// "Mit nächster Übung verbinden" (ADR-012).
    func linkWithNext(exerciseID: UUID) {
        edit { $0.link(exerciseID: exerciseID) }
    }

    /// "Supersatz auflösen".
    func unlink(exerciseID: UUID) {
        edit { $0.unlink(exerciseID: exerciseID) }
    }

    /// "An den Anfang", "Nach oben", "Nach unten" (issue #92). The next set, the Live Activity,
    /// and the watch follow on this update; a running rest or stopwatch goes on.
    func move(exerciseID: UUID, _ move: ExerciseOrder.Move) {
        edit { $0.move(exerciseID: exerciseID, move) }
    }

    /// A drag in "Reihenfolge".
    func moveExercises(from source: IndexSet, to destination: Int) {
        edit { $0.moveExercises(from: source, to: destination) }
    }
}
