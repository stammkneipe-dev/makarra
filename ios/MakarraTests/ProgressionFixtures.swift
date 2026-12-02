import Foundation

extension Fixture {
    /// `GET /api/stats/progression`: two sessions with a first best, one without.
    static let progressionOverview = """
    {
      "exercises": [
        {
          "exercise_id": "barbell-bench-press-medium-grip", "exercise_name": "Barbell Bench Press - Medium Grip",
          "exercise_name_de": "Bankdrücken mit Langhantel, mittlerer Griff", "muscle_group": "chest",
          "last_performed_on": "2026-12-01", "last_best": { "weight_kg": 62.5, "reps": 8 },
          "first_best_in_window": { "weight_kg": 60, "reps": 8 }, "sessions_in_window": 4,
          "suggestion": { "kind": "add_reps", "weight_kg": 62.5, "targets": [ { "set_number": 1, "reps": 9 } ] }
        },
        {
          "exercise_id": "pullups", "exercise_name": "Pullups", "exercise_name_de": null, "muscle_group": "back",
          "last_performed_on": "2026-11-28", "last_best": { "weight_kg": 0, "reps": 10 },
          "first_best_in_window": null, "sessions_in_window": 1,
          "suggestion": { "kind": "add_reps", "weight_kg": 0, "targets": [ { "set_number": 1, "reps": 11 } ] }
        }
      ]
    }
    """
}
