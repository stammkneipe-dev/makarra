import Foundation

/// Payloads shaped like openapi.json (components.schemas) and, for the four aggregates that are
/// still bare objects there, like src/types.ts. Field names and nullability follow the contract.
enum Fixture {
    static let strengthSession = """
    {
      "id": "6b1f0c2e-1d4b-4b8a-9a51-0d6c7f3e2a11",
      "client_request_id": "bot-2026-11-28-1",
      "performed_on": "2026-11-28",
      "type": "strength",
      "notes": null,
      "exercises": [
        {
          "id": "se-1",
          "exercise_id": "Barbell_Bench_Press_-_Medium_Grip",
          "exercise_name": "Barbell Bench Press - Medium Grip",
          "exercise_name_de": null,
          "position": 1,
          "notes": "pause reps",
          "sets": [
            { "id": "set-1", "set_number": 1, "reps": 8, "weight_kg": 80, "duration_s": null, "distance_m": null, "level": null },
            { "id": "set-2", "set_number": 2, "reps": 8, "weight_kg": 82.5, "duration_s": null, "distance_m": null, "level": null }
          ]
        }
      ],
      "created_at": "2026-11-28T17:02:11.418Z",
      "updated_at": "2026-11-28T17:02:11.418Z"
    }
    """

    static let bikeSession = """
    {
      "id": "0e7b2d55-3c8e-4f8f-8f3a-5b9c2d1e4f60",
      "client_request_id": null,
      "performed_on": "2026-11-29",
      "type": "bike",
      "notes": "Zwift, Watopia",
      "duration_min": 62,
      "distance_km": 28.4,
      "kcal": null,
      "created_at": "2026-11-29T08:15:42Z",
      "updated_at": "2026-11-29T08:20:00.003Z"
    }
    """

    /// `client_request_id`, `distance_km`, and `kcal` are optional in BikeWorkout; a bot may omit them.
    static let bikeSessionMinimal = """
    {
      "id": "b-2",
      "performed_on": "2026-11-30",
      "type": "bike",
      "notes": null,
      "duration_min": 45,
      "created_at": "2026-11-30T06:00:00.000Z",
      "updated_at": "2026-11-30T06:00:00.000Z"
    }
    """

    static var sessionList: String { "{ \"sessions\": [\(strengthSession), \(bikeSession)] }" }

    static let progressionNoHistory = """
    { "exercise_id": "Barbell_Squat", "suggestion": { "kind": "no_history", "sets": 3, "reps": 8 } }
    """

    static let progressionAddWeight = """
    { "exercise_id": "Barbell_Squat", "suggestion": { "kind": "add_weight", "weight_kg": 102.5, "reps": 8, "sets": 3 } }
    """

    static let progressionAddReps = """
    {
      "exercise_id": "Barbell_Squat",
      "suggestion": {
        "kind": "add_reps",
        "weight_kg": 100,
        "targets": [ { "set_number": 1, "reps": 12 }, { "set_number": 2, "reps": 11 }, { "set_number": 3, "reps": 10 } ]
      }
    }
    """

    static let progressionRepeat = """
    {
      "exercise_id": "Barbell_Squat",
      "suggestion": {
        "kind": "repeat",
        "sets": [
          { "set_number": 1, "reps": 8, "weight_kg": 100 },
          { "set_number": 2, "reps": 6, "weight_kg": 105 }
        ]
      }
    }
    """

    /// One point: `delta_kg` and `slope_kg_per_week` are null, `window_delta_kg` is 0.
    static let trendNullSlope = """
    {
      "from": "2026-06-01",
      "to": "2026-11-30",
      "points": [ { "id": "bw-1", "measured_on": "2026-11-30", "weight_kg": 84.2, "notes": null } ],
      "latest": { "id": "bw-1", "measured_on": "2026-11-30", "weight_kg": 84.2, "notes": null },
      "delta_kg": null,
      "window_delta_kg": 0,
      "slope_kg_per_week": null
    }
    """

    static let trendEmpty = """
    {
      "from": "2026-06-01",
      "to": "2026-11-30",
      "points": [],
      "latest": null,
      "delta_kg": null,
      "window_delta_kg": null,
      "slope_kg_per_week": null
    }
    """

    static let trendWithSlope = """
    {
      "from": "2026-06-01",
      "to": "2026-11-30",
      "points": [
        { "id": "bw-1", "measured_on": "2026-11-16", "weight_kg": 85.0, "notes": "morning" },
        { "id": "bw-2", "measured_on": "2026-11-30", "weight_kg": 84.2, "notes": null }
      ],
      "latest": { "id": "bw-2", "measured_on": "2026-11-30", "weight_kg": 84.2, "notes": null },
      "delta_kg": -0.8,
      "window_delta_kg": -0.8,
      "slope_kg_per_week": -0.4
    }
    """

    static let errorValidation = """
    {
      "error": {
        "code": "validation",
        "message": "Invalid session.",
        "details": { "issues": [ { "path": "duration_min", "message": "Not allowed on a strength session." } ] }
      }
    }
    """

    static let errorConflict = """
    {
      "error": {
        "code": "conflict",
        "message": "A bodyweight entry for this date exists.",
        "details": { "id": "bw-1", "reason": "duplicate_date" }
      }
    }
    """

    static let errorUnauthorized = """
    { "error": { "code": "unauthorized", "message": "A valid bearer token or session is required." } }
    """

    static let errorNotFound = """
    { "error": { "code": "not_found", "message": "No such session." } }
    """

    static let errorInternal = """
    { "error": { "code": "internal", "message": "Unexpected failure." } }
    """

    static let exerciseList = """
    {
      "exercises": [
        {
          "id": "Barbell_Squat",
          "user_id": null,
          "name": "Barbell Squat",
          "muscle_group": "legs",
          "kind": "strength",
          "video_url": "https://www.youtube.com/watch?v=example",
          "name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,
          "created_at": "2026-11-30T12:00:00.000Z"
        },
        {
          "id": "ergometer",
          "user_id": null,
          "name": "Ergometer",
          "muscle_group": "cardio",
          "kind": "bike",
          "video_url": null,
          "name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,
          "created_at": "2026-11-30T12:00:00.000Z"
        },
        {
          "id": "c-1",
          "user_id": "u-1",
          "name": "Landmine Press",
          "muscle_group": "shoulders",
          "kind": "strength",
          "video_url": null,
          "name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,
          "created_at": "2026-11-30T12:00:00.000Z"
        }
      ]
    }
    """

    static let bodyweightList = """
    {
      "entries": [
        { "id": "bw-2", "measured_on": "2026-11-30", "weight_kg": 84.2, "notes": null, "created_at": "2026-11-30T06:31:00.000Z" },
        { "id": "bw-1", "measured_on": "2026-11-16", "weight_kg": 85, "notes": "morning", "created_at": "2026-11-16T06:30:00.000Z" }
      ]
    }
    """

    static let profile = """
    {
      "display_name": "henry",
      "height_cm": 183,
      "weekly_strength_target": 3,
      "latest_bodyweight": { "measured_on": "2026-11-30", "weight_kg": 84.2 }
    }
    """

    static let profileFresh = """
    { "display_name": "henry", "height_cm": null, "weekly_strength_target": 3, "latest_bodyweight": null }
    """

    static let tokenList = """
    {
      "tokens": [
        { "id": "t-1", "name": "iPhone", "created_at": "2026-11-30T20:00:00.000Z", "last_used_at": "2026-11-30T20:05:00.000Z", "revoked_at": null },
        { "id": "t-2", "name": "Coach", "created_at": "2026-11-29T10:00:00.000Z", "last_used_at": null, "revoked_at": "2026-11-30T09:00:00.000Z" }
      ]
    }
    """

    static let tokenCreated = """
    {
      "id": "t-3",
      "name": "iPad",
      "created_at": "2026-11-30T21:00:00.000Z",
      "last_used_at": null,
      "revoked_at": null,
      "token": "ft_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    }
    """

    static let weeks = """
    {
      "target": 3,
      "weeks": [
        { "week_start": "2026-11-16", "week_end": "2026-11-22", "strength_sessions": 3, "bike_sessions": 1, "met_target": true },
        { "week_start": "2026-11-23", "week_end": "2026-11-29", "strength_sessions": 0, "bike_sessions": 0, "met_target": false },
        { "week_start": "2026-11-30", "week_end": "2026-12-06", "strength_sessions": 2, "bike_sessions": 2, "met_target": false }
      ]
    }
    """

    static let personalBest = """
    {
      "exercise_id": "Barbell_Squat",
      "best_weight": { "weight_kg": 110, "reps": 3, "performed_on": "2026-11-20", "session_id": "s-1", "set_number": 3 },
      "best_reps": { "weight_kg": 60, "reps": 20, "performed_on": "2026-10-02", "session_id": "s-0", "set_number": 1 },
      "best_epley": { "weight_kg": 100, "reps": 8, "performed_on": "2026-11-27", "session_id": "s-2", "set_number": 1, "epley_1rm": 126.67 }
    }
    """

    static let personalBestEmpty = """
    { "exercise_id": "Barbell_Squat", "best_weight": null, "best_reps": null, "best_epley": null }
    """

    static let history = """
    {
      "exercise": {
        "id": "Barbell_Squat", "user_id": null, "name": "Barbell Squat", "muscle_group": "legs",
        "kind": "strength", "video_url": null, "name_de": null, "instructions": [], "instructions_de": [], "image_count": 0, "created_at": "2026-11-30T12:00:00.000Z"
      },
      "entries": [
        { "session_id": "s-2", "performed_on": "2026-11-27", "sets": [ { "id": "x", "set_number": 1, "reps": 8, "weight_kg": 100, "duration_s": null, "distance_m": null, "level": null } ] }
      ]
    }
    """

    static let deleted = #"{ "deleted": true, "id": "bw-1" }"#
    static let health = #"{ "ok": true }"#
    static let authConfig = #"{ "providers": [ { "id": "access", "display_name": "Cloudflare Access" } ] }"#
}

extension String {
    var utf8Data: Data { Data(utf8) }
}
