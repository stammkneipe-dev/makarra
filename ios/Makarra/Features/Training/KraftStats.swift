import Foundation

/// Pure helpers for the Kraft tab's week ring, eight-week chart, and progression card.
enum KraftStats {
    struct TrainedExercise: Sendable, Equatable, Identifiable {
        let id: String
        let name: String
    }

    struct ProgressPoint: Sendable, Equatable, Identifiable {
        let sessionID: String
        let label: String
        let weightKg: Double
        let reps: Int

        var id: String { sessionID }
    }

    /// A target of zero counts as met, so the ring never divides by zero.
    static func ringFraction(done: Int, target: Int) -> Double {
        guard target > 0 else { return 1 }
        return min(1, Double(max(0, done)) / Double(target))
    }

    /// The heaviest set; on equal weight the one with more reps.
    static func heaviestSet(_ sets: [SetEntry]) -> SetEntry? {
        sets.max { ($0.weightKg, $0.reps) < ($1.weightKg, $1.reps) }
    }

    /// Exercises from strength workouts, most recently trained first, each once.
    static func trainedExercises(_ workouts: [Workout]) -> [TrainedExercise] {
        var seen = Swift.Set<String>()
        var result: [TrainedExercise] = []
        for workout in workouts {
            guard case .strength(let strength) = workout else { continue }
            for exercise in strength.exercises where seen.insert(exercise.exerciseID).inserted {
                result.append(TrainedExercise(id: exercise.exerciseID, name: exercise.exerciseName))
            }
        }
        return result
    }

    /// The heaviest set of the latest `limit` sessions, oldest first for the chart.
    static func progressPoints(_ history: ExerciseHistory, limit: Int = 12) -> [ProgressPoint] {
        history.entries.prefix(limit).compactMap { entry -> ProgressPoint? in
            guard let set = heaviestSet(entry.sets) else { return nil }
            return ProgressPoint(sessionID: entry.sessionID, label: entry.performedOn.description, weightKg: set.weightKg, reps: set.reps)
        }
        .reversed()
    }

    static func weekLabel(_ week: WeekStat) -> String {
        "\(week.weekStart.day).\(week.weekStart.month)."
    }

    /// The suggestion row: an SF Symbol and the German text per progression kind.
    static func suggestion(_ progression: Progression) -> (symbol: String, text: String) {
        switch progression {
        case .noHistory(let sets, let reps):
            ("sparkles", "Noch keine Sätze. Start: \(sets) × \(reps), Gewicht frei")
        case .addWeight(let weightKg, let reps, let sets):
            ("arrow.up.right", "\(weightKg.formatted()) kg bei \(sets) × \(reps)")
        case .addReps(let weightKg, _):
            ("arrow.up", "\(weightKg.formatted()) kg halten, +1 WH bis 12")
        case .repeat:
            ("arrow.uturn.backward", "Letzte Sätze wiederholen")
        }
    }
}
