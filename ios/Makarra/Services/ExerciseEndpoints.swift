import Foundation

/// The form of an own exercise (ADR-013). The app sets only the primary muscle; the server derives
/// `muscle_group` from it.
struct OwnExerciseDraft: Sendable, Equatable {
    enum Kind: String, Sendable, CaseIterable {
        case strength, cardio
    }

    var name: String
    var kind: Kind = .strength
    var muscle: Muscle?
    var equipment: ExerciseEquipment?
    var notes: String = ""
    /// Strength only: time for a hold like a wall sit (ADR-016).
    var measure: ExerciseMeasure = .reps

    init(name: String, kind: Kind = .strength) {
        self.name = name
        self.kind = kind
    }

    init<Row: ExerciseRow>(_ exercise: Row) {
        name = exercise.name
        kind = exercise.kind == .cardio ? .cardio : .strength
        muscle = exercise.primaryMuscle
        equipment = exercise.equipment
        notes = exercise.notes ?? ""
        measure = exercise.measure
    }

    var trimmedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    /// A strength exercise needs its muscle, or the volume stats could not count it (ADR-011).
    var canSave: Bool {
        !trimmedName.isEmpty && (kind == .cardio || muscle != nil)
    }
}

/// `POST /api/exercises` and the details of `PATCH /api/exercises/:id`. `kind` goes out only on create,
/// because it cannot change; `measure` only on a strength exercise.
struct OwnExerciseBody: Encodable, Sendable, Equatable {
    let draft: OwnExerciseDraft
    let includesKind: Bool

    private enum CodingKeys: String, CodingKey {
        case name, kind, muscles, equipment, notes, measure
    }

    private struct MuscleEntry: Encodable {
        let muscle: Muscle
        let role = ExerciseMuscle.Role.primary
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(draft.trimmedName, forKey: .name)
        if includesKind { try container.encode(draft.kind.rawValue, forKey: .kind) }
        if draft.kind == .strength, let muscle = draft.muscle {
            try container.encode([MuscleEntry(muscle: muscle)], forKey: .muscles)
        }
        if draft.kind == .strength { try container.encode(draft.measure, forKey: .measure) }
        try container.encode(draft.equipment, forKey: .equipment)
        let notes = draft.notes.trimmingCharacters(in: .whitespacesAndNewlines)
        try container.encode(notes.isEmpty ? nil : notes, forKey: .notes)
    }
}

/// `PATCH /api/exercises/:id` with one change, like `WorkoutChange`.
enum ExerciseChange: Encodable, Sendable, Equatable {
    case archived(Bool)
    case details(OwnExerciseDraft)

    private enum CodingKeys: String, CodingKey {
        case archived
    }

    func encode(to encoder: any Encoder) throws {
        switch self {
        case .archived(let archived):
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(archived, forKey: .archived)
        case .details(let draft):
            try OwnExerciseBody(draft: draft, includesKind: false).encode(to: encoder)
        }
    }
}

extension Endpoint where Response == ExerciseSummaryList {
    /// The shared catalog store (#201): list rows without the how-to steps, a fraction of the
    /// bytes. It asks for archived own exercises too, for Einstellungen. A Worker before #201
    /// ignores `fields` and sends the full list, which decodes the same.
    static func exerciseSummaries(includeArchived: Bool, gymActive: Bool = false) -> Self {
        Endpoint(.get, ["api", "exercises"], query: [
            URLQueryItem(name: "include_archived", value: includeArchived ? "true" : "false"),
            URLQueryItem(name: "fields", value: "summary"),
        ] + GymActiveQuery.items(active: gymActive))
    }
}

extension Endpoint where Response == ExerciseSuggestions {
    /// Ranked swap suggestions for a live exercise (issue #276); the app filters its cached
    /// catalog by primary muscle when this fails offline.
    static func similarExercises(id: String, gymActive: Bool = false) -> Self {
        Endpoint(.get, ["api", "exercises", id, "similar"], query: GymActiveQuery.items(active: gymActive))
    }
}

extension Endpoint where Response == SessionProposals {
    /// A session for the tapped muscles (issue #285), ranked by the server.
    static func sessionProposal(muscles: [Muscle], limit: Int = 5) -> Self {
        Endpoint(
            .get,
            ["api", "session-proposal"],
            query: muscles.map { URLQueryItem(name: "muscles", value: $0.rawValue) }
                + [URLQueryItem(name: "limit", value: String(limit))]
        )
    }
}

extension Endpoint where Response == Exercise {
    static func createExercise(_ draft: OwnExerciseDraft) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "exercises"], body: try MakarraJSON.encode(OwnExerciseBody(draft: draft, includesKind: true)))
    }

    static func updateExercise(id: String, _ change: ExerciseChange) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "exercises", id], body: try MakarraJSON.encode(change))
    }
}

extension Endpoint where Response == Deleted {
    static func deleteExercise(id: String) -> Self { Endpoint(.delete, ["api", "exercises", id]) }
}
