import Foundation

/// The draft as `WorkoutFlow` sees it, and the superset edits of the live workout (ADR-012).
extension WorkoutDraft {
    var flow: [FlowExercise] {
        exercises.map { exercise in
            FlowExercise(
                superset: exercise.superset,
                strength: !exercise.isCardio,
                sets: exercise.sets.map { FlowSet(done: $0.done, warmup: $0.isWarmup, cardio: $0.cardio != nil, restSeconds: $0.restSeconds) }
            )
        }
    }

    var nextOpenPath: SetPath? { WorkoutFlow.nextOpenSet(flow) }

    /// The exercise holding the next open set, nil when every set is done.
    var nextOpenExercise: DraftExercise? {
        nextOpenPath.map { exercises[$0.exercise] }
    }

    /// "B1" when the next open set is a superset work set, nil otherwise.
    var nextLabel: String? {
        nextOpenPath.flatMap { WorkoutFlow.label($0, in: flow) }
    }

    /// "B1 Rudern" or just "Rudern": the next open set as the notification and VoiceOver name it.
    var nextSetName: String? {
        guard let exercise = nextOpenExercise else { return nil }
        guard let label = nextLabel else { return exercise.name }
        return String(localized: "\(label) \(exercise.name)")
    }

    /// What follows checking off the set at `path`, which is already marked done.
    func after(_ path: SetPath) -> AfterSet {
        let set = exercises[path.exercise].sets[path.set]
        return WorkoutFlow.after(path, in: flow, durationS: set.cardio?.durationS)
    }

    /// "A", "B" for a superset member, nil for a plain exercise.
    func letter(of exercise: DraftExercise) -> String? {
        exercises.firstIndex { $0.id == exercise.id }.flatMap { WorkoutFlow.letter(of: $0, in: flow) }
    }

    /// The other members of the exercise's superset, for "Supersatz mit Rudern".
    func partners(of exercise: DraftExercise) -> [DraftExercise] {
        guard let index = exercises.firstIndex(where: { $0.id == exercise.id }),
              let group = WorkoutFlow.group(of: index, in: flow)
        else { return [] }
        return group.filter { $0 != index }.map { exercises[$0] }
    }

    func canLink(_ exercise: DraftExercise) -> Bool {
        exercises.firstIndex { $0.id == exercise.id }.map { linked(at: $0) != nil } ?? false
    }

    /// "Mit nächster Übung verbinden".
    mutating func link(exerciseID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }), let numbers = linked(at: index) else { return }
        apply(numbers)
    }

    /// "Supersatz auflösen".
    mutating func unlink(exerciseID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }) else { return }
        apply(SupersetLinks.unlinked(exercises.map(\.superset), at: index))
    }

    private func linked(at index: Int) -> [Int?]? {
        SupersetLinks.linked(exercises.map(\.superset), strength: exercises.map { !$0.isCardio }, at: index)
    }

    private mutating func apply(_ numbers: [Int?]) {
        for index in exercises.indices { exercises[index].superset = numbers[index] }
    }
}

extension WorkoutDraft.DraftExercise {
    /// "A1" in a superset, else "Aufwärmen 1" or "Satz 1" from `label(of:)`.
    func label(of set: WorkoutDraft.DraftSet, letter: String?) -> String {
        guard let letter, !set.isWarmup else { return label(of: set) }
        let number = (sets.filter { !$0.isWarmup }.firstIndex { $0.id == set.id } ?? 0) + 1
        return letter + String(number)
    }
}

extension WorkoutDraft {
    /// Starts the countdown `after` asks for; `.next` ends a running rest, so the next member of
    /// the round starts without one.
    mutating func startCountdown(_ after: AfterSet, now: Date) {
        switch after {
        case .rest(let seconds): rest.start(seconds: seconds, now: now)
        case .interval(let seconds): rest.startInterval(seconds: seconds, now: now)
        case .next: rest.skip()
        }
    }
}
