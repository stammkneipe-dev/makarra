import Foundation

// Shapes from openapi.json, components.schemas. Keys are spelled out instead of
// `.convertFromSnakeCase`, so a renamed field fails to compile against the fixtures, not silently.

enum ExerciseKind: String, Codable, Sendable, CaseIterable {
    case strength
    case bike
}

/// `Exercise`. `userID` is nil for global catalog rows.
struct Exercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    @Nullable var userID: String?
    let name: String
    let muscleGroup: String
    let kind: ExerciseKind
    @Nullable var videoURL: String?
    /// German catalog name; nil for custom exercises.
    @Nullable var nameDE: String?
    let instructions: [String]
    let instructionsDE: [String]
    /// How-to images 0..<imageCount in the public bucket, see `ExerciseImages`.
    let imageCount: Int
    let createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case userID = "user_id"
        case name
        case muscleGroup = "muscle_group"
        case kind
        case videoURL = "video_url"
        case nameDE = "name_de"
        case instructions
        case instructionsDE = "instructions_de"
        case imageCount = "image_count"
        case createdAt = "created_at"
    }

    /// The name to show: German when the catalog has one.
    var displayName: String { nameDE ?? name }
}

/// `Set`. Named `SetEntry` as in src/types.ts, because `Set` is the Swift collection.
struct SetEntry: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let setNumber: Int
    let reps: Int
    let weightKg: Double

    enum CodingKeys: String, CodingKey {
        case id
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
    }
}

struct WorkoutExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    let position: Int
    @Nullable var notes: String?
    let sets: [SetEntry]

    enum CodingKeys: String, CodingKey {
        case id
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case position
        case notes
        case sets
    }

    var displayName: String { exerciseNameDE ?? exerciseName }
}

/// `StrengthWorkout` without its `type` tag; `Workout` owns the tag.
struct StrengthWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let clientRequestID: String?
    let performedOn: CalendarDate
    @Nullable var notes: String?
    let exercises: [WorkoutExercise]
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case exercises
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

/// `BikeWorkout` without its `type` tag; `Workout` owns the tag.
struct BikeWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let clientRequestID: String?
    let performedOn: CalendarDate
    @Nullable var notes: String?
    let durationMin: Int
    let distanceKm: Double?
    let kcal: Int?
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case durationMin = "duration_min"
        case distanceKm = "distance_km"
        case kcal
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

/// `Workout`, the `oneOf` over `type`. A strength session without `exercises` or a bike
/// session without `duration_min` cannot be built, so no view has to handle one.
enum Workout: Codable, Sendable, Equatable, Identifiable {
    case strength(StrengthWorkout)
    case bike(BikeWorkout)

    var id: String {
        switch self {
        case .strength(let session): session.id
        case .bike(let session): session.id
        }
    }

    var performedOn: CalendarDate {
        switch self {
        case .strength(let session): session.performedOn
        case .bike(let session): session.performedOn
        }
    }

    private enum TagKey: String, CodingKey {
        case type
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: TagKey.self)
        switch try container.decode(ExerciseKind.self, forKey: .type) {
        case .strength: self = .strength(try StrengthWorkout(from: decoder))
        case .bike: self = .bike(try BikeWorkout(from: decoder))
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: TagKey.self)
        switch self {
        case .strength(let session):
            try container.encode(ExerciseKind.strength, forKey: .type)
            try session.encode(to: encoder)
        case .bike(let session):
            try container.encode(ExerciseKind.bike, forKey: .type)
            try session.encode(to: encoder)
        }
    }
}
