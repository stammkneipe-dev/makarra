import Foundation

/// The workout in progress. It is saved after every change and sent as one `POST /api/sessions`
/// only when Henry finishes, so a flaky gym connection loses nothing and a retry cannot double it.
struct WorkoutDraft: Codable, Sendable, Equatable {
    struct DraftSet: Codable, Sendable, Equatable, Identifiable {
        let id: UUID
        var reps: Int
        var weightKg: Double?
        var restSeconds: Int
        var done: Bool
        /// Set on a cardio set; checking it off counts this interval down instead of a rest.
        /// Optional, so drafts saved before cardio still load.
        var cardio: CardioInterval?
        /// True on a warm-up strength set (ADR-009). Optional, so drafts saved before warm-ups load.
        var warmup: Bool?

        var isWarmup: Bool { warmup == true }

        static func cardioStarter() -> DraftSet {
            DraftSet(id: UUID(), reps: 1, weightKg: nil, restSeconds: 0, done: false, cardio: .starter)
        }
    }

    struct DraftExercise: Codable, Sendable, Equatable, Identifiable {
        let id: UUID
        let exerciseID: String
        let name: String
        let notes: String?
        var sets: [DraftSet]
    }

    static let defaultRestSeconds = 120

    /// Created once when the workout starts; every retry of the final post reuses it.
    let clientRequestID: String
    let planID: String?
    let title: String
    let performedOn: CalendarDate
    var exercises: [DraftExercise]
    var rest = RestTimer()
    /// Set when the workout starts; the Health export runs from here to "Training beenden".
    /// Optional so drafts saved before this field still load.
    var startedAt: Date?

    static func from(plan: Plan, performedOn: CalendarDate, clientRequestID: String) -> WorkoutDraft {
        WorkoutDraft(
            clientRequestID: clientRequestID,
            planID: plan.id,
            title: plan.title,
            performedOn: performedOn,
            exercises: plan.exercises.map { exercise in
                DraftExercise(
                    id: UUID(),
                    exerciseID: exercise.exerciseID,
                    name: exercise.displayName,
                    notes: exercise.notes,
                    sets: (exercise.warmupSets + exercise.sets).map {
                        DraftSet(
                            id: UUID(), reps: $0.reps, weightKg: $0.weightKg, restSeconds: $0.restSeconds, done: false,
                            cardio: $0.cardio, warmup: $0.warmup ? true : nil
                        )
                    }
                )
            }
        )
    }

    static func free(performedOn: CalendarDate, clientRequestID: String) -> WorkoutDraft {
        WorkoutDraft(clientRequestID: clientRequestID, planID: nil, title: "Freies Training", performedOn: performedOn, exercises: [])
    }

    var doneSetCount: Int {
        exercises.reduce(0) { count, exercise in count + exercise.sets.filter(\.done).count }
    }

    /// Completed sets without warm-ups: what the finish button counts, like every stat does.
    var doneWorkSetCount: Int {
        exercises.reduce(0) { count, exercise in count + exercise.sets.filter { $0.done && !$0.isWarmup }.count }
    }

    /// Seconds of the completed cardio sets.
    var cardioSeconds: Int {
        exercises.reduce(0) { total, exercise in
            total + exercise.sets.filter(\.done).reduce(0) { $0 + ($1.cardio?.durationS ?? 0) }
        }
    }

    /// Only completed sets are logged, warm-ups apart from work sets. A set without a weight is
    /// bodyweight and goes in as 0 kg; a cardio set goes in as its interval. An exercise with only
    /// warm-ups done is logged too.
    func newWorkout() -> NewWorkout? {
        let logged = exercises.compactMap { exercise -> NewWorkoutExercise? in
            let done = exercise.sets.filter(\.done)
            let body = { (set: DraftSet) in set.cardio.map(NewSet.cardio) ?? .strength(reps: set.reps, weightKg: set.weightKg ?? 0) }
            let warmups = done.filter(\.isWarmup).map(body)
            let sets = done.filter { !$0.isWarmup }.map(body)
            guard !warmups.isEmpty || !sets.isEmpty else { return nil }
            return NewWorkoutExercise(exerciseID: exercise.exerciseID, notes: nil, warmupSets: warmups, sets: sets)
        }
        guard !logged.isEmpty else { return nil }
        return .strength(clientRequestID: clientRequestID, performedOn: performedOn, notes: planID == nil ? nil : title, exercises: logged)
    }
}

protocol DraftStore: Sendable {
    func load() -> WorkoutDraft?
    func save(_ draft: WorkoutDraft?)
}

/// The draft as one JSON file in Application Support. A disk error only costs the crash safety,
/// never the workout on screen, so failures are not surfaced.
struct FileDraftStore: DraftStore {
    private let url: URL

    init(fileName: String = "workout-draft.json") {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? FileManager.default.temporaryDirectory
        url = base.appending(path: fileName)
    }

    func load() -> WorkoutDraft? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? MakarraJSON.decode(WorkoutDraft.self, from: data)
    }

    func save(_ draft: WorkoutDraft?) {
        guard let draft else {
            try? FileManager.default.removeItem(at: url)
            return
        }
        guard let data = try? MakarraJSON.encode(draft) else { return }
        try? data.write(to: url, options: .atomic)
    }
}

extension WorkoutDraft {
    var flow: [FlowExercise] {
        exercises.map { exercise in
            FlowExercise(
                superset: nil,
                strength: !exercise.sets.contains { $0.cardio != nil },
                sets: exercise.sets.map { FlowSet(done: $0.done, warmup: $0.isWarmup, cardio: $0.cardio != nil, restSeconds: $0.restSeconds) }
            )
        }
    }

    /// The exercise holding the next open set, nil when every set is done.
    var nextOpenExercise: DraftExercise? {
        WorkoutFlow.nextOpenSet(flow).map { exercises[$0.exercise] }
    }
}
