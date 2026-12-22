import Foundation

// Account, token, and bookkeeping shapes from openapi.json, components.schemas.

struct Bodyweight: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let measuredOn: CalendarDate
    let weightKg: Double
    @Nullable var notes: String?
    let createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case measuredOn = "measured_on"
        case weightKg = "weight_kg"
        case notes
        case createdAt = "created_at"
    }
}

struct Profile: Codable, Sendable, Equatable {
    struct LatestBodyweight: Codable, Sendable, Equatable {
        let measuredOn: CalendarDate
        let weightKg: Double

        enum CodingKeys: String, CodingKey {
            case measuredOn = "measured_on"
            case weightKg = "weight_kg"
        }
    }

    /// The account id, from a Worker that sends it. Optional so an older Worker still decodes;
    /// `LoginState` then reads the id from the export document once.
    let id: String?
    let displayName: String
    @Nullable var heightCm: Int?
    let weeklyStrengthTarget: Int
    /// Plain optionals: a Worker before ADR-029 does not send these keys.
    let barWeightKg: Double?
    let enabledPlatesKg: [Double]?
    let plateColors: [String: String]?
    /// Marked joints (issue #438); nil from a Worker before the field existed.
    let limitedJoints: [String]?
    @Nullable var latestBodyweight: LatestBodyweight?

    enum CodingKeys: String, CodingKey {
        case id
        case displayName = "display_name"
        case heightCm = "height_cm"
        case weeklyStrengthTarget = "weekly_strength_target"
        case barWeightKg = "bar_weight_kg"
        case enabledPlatesKg = "enabled_plates_kg"
        case plateColors = "plate_colors"
        case limitedJoints = "limited_joints"
        case latestBodyweight = "latest_bodyweight"
    }

    /// The barbell settings with the server defaults for a Worker that predates them (ADR-029).
    var plateSettings: PlateSettings {
        PlateSettings(
            barKg: barWeightKg ?? 20,
            enabledPlatesKg: enabledPlatesKg ?? PlateSettings.allPlates,
            plateColors: plateColors ?? [:]
        )
    }
}

struct ApiTokenInfo: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let name: String
    let createdAt: Date
    @Nullable var lastUsedAt: Date?
    @Nullable var revokedAt: Date?
    let kind: ApiTokenKind?
    let expiresAt: Date?

    var isRevoked: Bool { revokedAt != nil }

    func isExpired(at date: Date) -> Bool {
        expiresAt.map { $0 <= date } ?? false
    }

    enum CodingKeys: String, CodingKey {
        case id
        case name
        case createdAt = "created_at"
        case lastUsedAt = "last_used_at"
        case revokedAt = "revoked_at"
        case kind
        case expiresAt = "expires_at"
    }
}

/// `ApiTokenCreated`: `ApiTokenInfo` plus the value, which the server shows exactly once.
struct ApiTokenCreated: Decodable, Sendable, Equatable {
    let info: ApiTokenInfo
    let token: String

    private enum CodingKeys: String, CodingKey {
        case token
    }

    init(from decoder: any Decoder) throws {
        info = try ApiTokenInfo(from: decoder)
        token = try decoder.container(keyedBy: CodingKeys.self).decode(String.self, forKey: .token)
    }
}

struct AuthConfig: Codable, Sendable, Equatable {
    struct Provider: Codable, Sendable, Equatable, Identifiable {
        let id: String
        let displayName: String

        enum CodingKeys: String, CodingKey {
            case id
            case displayName = "display_name"
        }
    }

    let providers: [Provider]
}

/// `User`: the account row. Its `email` is what `DELETE /api/account` must be confirmed with.
struct AccountUser: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let email: String
    let createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case email
        case createdAt = "created_at"
    }
}

/// `Export`, read only for `user`: `Profile` has no email, and the export is the one bearer route
/// that returns it. The remaining keys are ignored, not validated.
struct AccountExport: Decodable, Sendable, Equatable {
    let user: AccountUser
}

/// `Deleted`: `{ "deleted": true, "id": string }`.
struct Deleted: Codable, Sendable, Equatable {
    let deleted: TrueLiteral
    let id: String
}

/// A 204 response without a body, for endpoints such as `DELETE /api/gyms/active`.
struct EmptyResponse: Decodable, Sendable, Equatable, EmptyResponseDecodable {
    static var empty: EmptyResponse { EmptyResponse() }
}

/// Marker for response types decoded from an empty 204 body.
protocol EmptyResponseDecodable {
    static var empty: Self { get }
}

/// `Health`: `{ "ok": true }`.
struct Health: Codable, Sendable, Equatable {
    let ok: TrueLiteral
}

// Named list envelopes. Success JSON is the resource or an object with a named list.

struct WorkoutList: Codable, Sendable, Equatable {
    let sessions: [Workout]
    /// Rows the server returned before unknown workout types were skipped, for paging (#39).
    let rawCount: Int
    /// Oldest `performed_on` among all returned rows, including skipped types, for paging (#39).
    let oldestPerformedOn: CalendarDate?

    enum CodingKeys: String, CodingKey {
        case sessions
    }

    private struct RawSession: Decodable {
        let performedOn: CalendarDate

        enum CodingKeys: String, CodingKey {
            case performedOn = "performed_on"
        }
    }

    init(sessions: [Workout]) {
        self.sessions = sessions
        rawCount = sessions.count
        oldestPerformedOn = sessions.map(\.performedOn).min()
    }

    /// Skips workout types newer than this app version instead of failing the list.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        sessions = try container.decode(KnownElements<Workout>.self, forKey: .sessions).elements
        if let raw = try? container.decode([RawSession].self, forKey: .sessions) {
            rawCount = raw.count
            oldestPerformedOn = raw.map(\.performedOn).min()
        } else {
            rawCount = sessions.count
            oldestPerformedOn = sessions.map(\.performedOn).min()
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(sessions, forKey: .sessions)
    }
}

struct BodyweightList: Codable, Sendable, Equatable {
    let entries: [Bodyweight]
}

struct ExerciseList: Codable, Sendable, Equatable {
    let exercises: [Exercise]

    enum CodingKeys: String, CodingKey {
        case exercises
    }

    init(exercises: [Exercise]) {
        self.exercises = exercises
    }

    /// Skips exercise kinds newer than this app version instead of failing the catalog.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        exercises = try container.decode(KnownElements<Exercise>.self, forKey: .exercises).elements
    }
}

/// `GET /api/exercises?fields=summary` (#201): the same envelope as `ExerciseList`, without steps.
struct ExerciseSummaryList: Decodable, Sendable, Equatable {
    let exercises: [ExerciseSummary]

    enum CodingKeys: String, CodingKey {
        case exercises
    }

    /// Skips exercise kinds newer than this app version instead of failing the catalog.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        exercises = try container.decode(KnownElements<ExerciseSummary>.self, forKey: .exercises).elements
    }
}

struct TokenList: Codable, Sendable, Equatable {
    let tokens: [ApiTokenInfo]
}
