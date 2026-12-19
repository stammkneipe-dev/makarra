import Foundation

/// The frozen workout payload of the first finish attempt (#25), and the validation of a draft
/// against the Worker's caps (#11, #23).
extension WorkoutDraft {
    struct Submitted: Codable, Sendable, Equatable {
        struct Set: Codable, Sendable, Equatable {
            enum Kind: String, Codable, Sendable {
                case strength
                case hold
                case cardio
            }

            var kind: Kind
            var reps: Int?
            var weightKg: Double?
            var durationS: Int?
            var distanceM: Int?
            var level: Int?
            var setType: SetType?
            var rpe: Double?
            var rir: Int?

            init(_ rated: RatedSet) {
                setType = rated.setType == .normal ? nil : rated.setType
                rpe = rated.rpe
                rir = rated.rir
                switch rated.set {
                case .strength(let reps, let weightKg):
                    kind = .strength
                    self.reps = reps
                    self.weightKg = weightKg
                case .hold(let seconds, let weightKg):
                    kind = .hold
                    durationS = seconds
                    self.weightKg = weightKg
                case .cardio(let interval):
                    kind = .cardio
                    durationS = interval.durationS
                    level = interval.level
                    distanceM = interval.distanceM
                }
            }

            init(_ entry: SetEntry, timed: Bool) {
                setType = entry.setType == .normal ? nil : entry.setType
                rpe = entry.rpe
                rir = entry.rir
                if timed, let seconds = entry.durationS {
                    kind = .hold
                    durationS = seconds
                    weightKg = entry.weightKg
                } else if let interval = entry.cardio {
                    kind = .cardio
                    durationS = interval.durationS
                    level = interval.level
                    distanceM = interval.distanceM
                } else {
                    kind = .strength
                    reps = entry.reps
                    weightKg = entry.weightKg
                }
            }

            var rated: RatedSet {
                let base: NewSet = switch kind {
                case .strength: .strength(reps: reps ?? 1, weightKg: weightKg ?? 0)
                case .hold: .hold(seconds: durationS ?? 1, weightKg: weightKg ?? 0)
                case .cardio: .cardio(CardioInterval(durationS: durationS ?? 1, level: level, distanceM: distanceM))
                }
                return RatedSet(base, setType: setType, rpe: rpe, rir: rir)
            }
        }

        struct Exercise: Codable, Sendable, Equatable {
            let exerciseID: String
            let notes: String?
            let superset: Int?
            let warmupSets: [Set]
            let sets: [Set]

            init(_ exercise: NewWorkoutExercise) {
                exerciseID = exercise.exerciseID
                notes = exercise.notes
                superset = exercise.superset
                warmupSets = exercise.warmupSets.map(Set.init)
                sets = exercise.sets.map(Set.init)
            }

            var body: NewWorkoutExercise {
                var body = NewWorkoutExercise(exerciseID: exerciseID, notes: notes, sets: sets.map(\.rated))
                body.superset = superset
                body.warmupSets = warmupSets.map(\.rated)
                return body
            }
        }

        let clientRequestID: String
        let performedOn: CalendarDate
        let notes: String?
        let exercises: [Exercise]

        init?(from draft: WorkoutDraft) {
            guard let workout = draft.newWorkout(), case .strength(let requestID, let performedOn, let notes, let exercises) = workout else {
                return nil
            }
            clientRequestID = requestID
            self.performedOn = performedOn
            self.notes = notes
            self.exercises = exercises.map(Exercise.init)
        }

        init(clientRequestID: String, performedOn: CalendarDate, notes: String?, exercises: [Exercise]) {
            self.clientRequestID = clientRequestID
            self.performedOn = performedOn
            self.notes = notes
            self.exercises = exercises
        }

        var workout: NewWorkout {
            .strength(clientRequestID: clientRequestID, performedOn: performedOn, notes: notes, exercises: exercises.map(\.body))
        }
    }

    /// Why the draft cannot be posted, naming the row to fix (#23).
    enum ValidationProblem: Equatable, Sendable {
        case tooManyExercises(Int)
        case tooManyWarmups(exercise: String, count: Int)
        case tooManySets(exercise: String, count: Int)
        case invalidSet(exercise: String, set: String, detail: String)

        var message: String {
            switch self {
            case .tooManyExercises(let count):
                String(localized: "Zu viele Übungen: \(count) von höchstens \(WorkoutDraft.maxLoggedExercises).")
            case .tooManyWarmups(let exercise, let count):
                String(localized: "\(exercise): \(count) Aufwärmsätze, höchstens \(WorkoutDraft.maxWarmupSets).")
            case .tooManySets(let exercise, let count):
                String(localized: "\(exercise): \(count) Sätze, höchstens \(WorkoutDraft.maxWorkSets).")
            case .invalidSet(let exercise, let set, let detail):
                String(localized: "\(exercise) · \(set): \(detail)")
            }
        }
    }

    /// Caps and field bounds the Worker will refuse, checked before posting so the offending row
    /// can be fixed in the live editor instead of a rejected finish.
    var validationProblem: ValidationProblem? {
        let logged = exercises.filter { $0.sets.contains(where: \.done) }
        if logged.count > Self.maxLoggedExercises { return .tooManyExercises(logged.count) }
        for exercise in logged {
            let done = exercise.sets.filter(\.done)
            let warmups = done.filter(\.isWarmup)
            let work = done.filter { !$0.isWarmup }
            if warmups.count > Self.maxWarmupSets { return .tooManyWarmups(exercise: exercise.name, count: warmups.count) }
            if work.count > Self.maxWorkSets { return .tooManySets(exercise: exercise.name, count: work.count) }
            for set in done {
                if let hold = set.hold, !(1...36_000).contains(hold) {
                    return .invalidSet(exercise: exercise.name, set: exercise.label(of: set), detail: String(localized: "Zeit außerhalb von 1 bis 36000 Sekunden."))
                }
                if let cardio = set.cardio {
                    if !(1...36_000).contains(cardio.durationS) {
                        return .invalidSet(exercise: exercise.name, set: exercise.label(of: set), detail: String(localized: "Dauer außerhalb von 1 bis 36000 Sekunden."))
                    }
                    if let level = cardio.level, !(0...50).contains(level) {
                        return .invalidSet(exercise: exercise.name, set: exercise.label(of: set), detail: String(localized: "Stufe außerhalb von 0 bis 50."))
                    }
                    continue
                }
                if !DraftSet.repsRange.contains(set.reps) {
                    return .invalidSet(exercise: exercise.name, set: exercise.label(of: set), detail: String(localized: "Wiederholungen außerhalb von 1 bis 100."))
                }
                let weight = set.weightKg ?? 0
                if !WeightInput.range.contains(weight) {
                    return .invalidSet(exercise: exercise.name, set: exercise.label(of: set), detail: String(localized: "Gewicht außerhalb von 0 bis 500 kg."))
                }
            }
        }
        return nil
    }
}
