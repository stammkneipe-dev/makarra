import Foundation
import Observation

/// When a workout counts as edited. The server bumps `updated_at` on every write to the session,
/// its exercises, or its sets; the first save lands within seconds of `created_at`.
enum WorkoutEdits {
    static let threshold: TimeInterval = 60

    static func editedAt(createdAt: Date, updatedAt: Date) -> Date? {
        updatedAt.timeIntervalSince(createdAt) > threshold ? updatedAt : nil
    }

    static func editedAt(_ workout: Workout) -> Date? {
        switch workout {
        case .strength(let session): editedAt(createdAt: session.createdAt, updatedAt: session.updatedAt)
        case .bike(let ride): editedAt(createdAt: ride.createdAt, updatedAt: ride.updatedAt)
        case .swim(let swim): editedAt(createdAt: swim.createdAt, updatedAt: swim.updatedAt)
        }
    }
}

/// Edits one logged workout in place. Every change is its own request, followed by a reload, so the
/// view always shows what the server stored and a failed write loses only that one change.
@MainActor
@Observable
final class WorkoutEditor {
    /// Reps for a set added to an exercise that has none to copy.
    static let defaultReps = 8

    private(set) var workout: Workout
    private(set) var saving = false
    /// True once a write went through; the list behind the detail reloads then.
    private(set) var changed = false
    private(set) var error: APIError?
    /// The plan this session finished (#228); nil until loaded, offline, or for a free workout.
    private(set) var plan: Plan?

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let now: @Sendable () -> Date
    /// One FIFO write gate for the editor, so quick edits cannot race each other (#43).
    @ObservationIgnored private var writing = false
    @ObservationIgnored private var writeWaiters: [CheckedContinuation<Void, Never>] = []
    @ObservationIgnored private var pendingWrites = 0

    private struct SetUpdate {
        let set: NewSet
        let warmup: Bool?
    }

    init(workout: Workout, app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.workout = workout
        self.app = app
        self.now = now
    }

    var editedAt: Date? { WorkoutEdits.editedAt(workout) }

    var notes: String? {
        switch workout {
        case .strength(let session): session.notes
        case .bike(let ride): ride.notes
        case .swim(let swim): swim.notes
        }
    }

    /// The latest day the date picker may offer.
    var today: CalendarDate? { CalendarDate.today(now: now()) }

    func setEffort(_ change: SetEffortChange, of set: SetEntry) async {
        do {
            await write(try .updateEffort(id: set.id, change))
        } catch {
            fail(.invalidRequest(error.detail))
        }
    }

    func setReps(_ reps: Int, of set: SetEntry) async {
        guard reps != set.reps, set.cardio == nil else { return }
        await editSet(set.id) { current in
            guard current.cardio == nil, current.reps != reps else { return nil }
            return SetUpdate(set: .strength(reps: reps, weightKg: current.weightKg), warmup: nil)
        }
    }

    func setWeight(_ weight: Double, of set: SetEntry) async {
        guard weight != set.weightKg, set.cardio == nil else { return }
        await editSet(set.id) { current in
            guard current.cardio == nil, current.weightKg != weight else { return nil }
            return SetUpdate(set: .strength(reps: current.reps, weightKg: weight), warmup: nil)
        }
    }

    /// Switches a strength set between warm-up and work set (ADR-009).
    func toggleWarmup(_ set: SetEntry, timed: Bool = false) async {
        if timed, set.durationS != nil {
            await editSet(set.id) { current in
                guard let seconds = current.durationS else { return nil }
                return SetUpdate(set: .hold(seconds: seconds, weightKg: current.weightKg), warmup: !current.warmup)
            }
            return
        }
        guard set.cardio == nil else { return }
        await editSet(set.id) { current in
            guard current.cardio == nil else { return nil }
            return SetUpdate(set: .strength(reps: current.reps, weightKg: current.weightKg), warmup: !current.warmup)
        }
    }

    /// Copies the last warm-up, or adds the empty bar for 10.
    func appendWarmup(to entry: WorkoutExercise) async {
        await serialized { [self] in
            guard let latest = currentExercise(id: entry.id) else { return }
            let last = latest.warmupSets.last
            let half = max(HoldFormat.step, (latest.sets.first?.durationS ?? HoldFormat.starter) / 2)
            let set: NewSet = latest.isTimed
                ? .hold(seconds: last?.durationS ?? half, weightKg: 0)
                : .strength(reps: last?.reps ?? 10, weightKg: last?.weightKg ?? WarmupRamp.barKg)
            await appendSetPayload(entryID: latest.id, set: set, warmup: true)
        }
    }

    /// The seconds of a time set (ADR-016); the weight stays.
    func setHold(_ seconds: Int, of set: SetEntry) async {
        guard seconds != set.durationS else { return }
        await editSet(set.id) { current in
            guard current.durationS != seconds else { return nil }
            return SetUpdate(set: .hold(seconds: seconds, weightKg: current.weightKg), warmup: nil)
        }
    }

    func setHoldWeight(_ weight: Double, of set: SetEntry) async {
        guard weight != set.weightKg, set.durationS != nil else { return }
        await editSet(set.id) { current in
            guard let seconds = current.durationS, current.weightKg != weight else { return nil }
            return SetUpdate(set: .hold(seconds: seconds, weightKg: weight), warmup: nil)
        }
    }

    /// Sends the duration, level, and distance of a cardio set; a strength set is left alone.
    func setInterval(_ interval: CardioInterval, of set: SetEntry) async {
        guard let current = set.cardio, current != interval else { return }
        await editSet(set.id) { latest in
            guard latest.cardio != nil else { return nil }
            return SetUpdate(set: .cardio(interval), warmup: nil)
        }
    }

    /// Changes only the duration of a cardio interval, from the latest stored level/distance (#43).
    func setCardioDuration(_ durationS: Int, of set: SetEntry) async {
        guard set.cardio?.durationS != durationS else { return }
        await editSet(set.id) { latest in
            guard var interval = latest.cardio, interval.durationS != durationS else { return nil }
            interval.durationS = durationS
            return SetUpdate(set: .cardio(interval), warmup: nil)
        }
    }

    /// Changes only the level of a cardio interval, from the latest stored duration/distance (#43).
    func setCardioLevel(_ level: Int?, of set: SetEntry) async {
        guard set.cardio?.level != level else { return }
        await editSet(set.id) { latest in
            guard var interval = latest.cardio, interval.level != level else { return nil }
            interval.level = level
            return SetUpdate(set: .cardio(interval), warmup: nil)
        }
    }

    /// Copies the last set, so the usual "one more like that" is one tap. A cardio entry copies
    /// the interval.
    func appendSet(to entry: WorkoutExercise) async {
        await serialized { [self] in
            guard let latest = currentExercise(id: entry.id) else { return }
            let last = latest.sets.last
            let set: NewSet = if latest.isTimed {
                .hold(seconds: last?.durationS ?? HoldFormat.starter, weightKg: last?.weightKg ?? 0)
            } else {
                last?.cardio.map(NewSet.cardio) ?? .strength(reps: last?.reps ?? Self.defaultReps, weightKg: last?.weightKg ?? 0)
            }
            await appendSetPayload(entryID: latest.id, set: set, warmup: false)
        }
    }

    func deleteSet(_ set: SetEntry) async {
        await write(.deleteSet(id: set.id))
    }

    /// Adds the exercise with one set to fill in: bodyweight for strength, five minutes for cardio.
    func addExercise<Row: ExerciseRow>(_ exercise: Row) async {
        let set: NewSet = if exercise.kind == .cardio {
            .cardio(.starter)
        } else if exercise.measure == .time {
            .hold(seconds: HoldFormat.starter, weightKg: 0)
        } else {
            .strength(reps: Self.defaultReps, weightKg: 0)
        }
        let entry = NewWorkoutExercise(exerciseID: exercise.id, notes: nil, sets: [RatedSet(set)])
        do {
            await write(try .addSessionExercise(sessionID: workout.id, entry))
        } catch {
            self.error = .invalidRequest(error.detail)
        }
    }

    func deleteExercise(_ entry: WorkoutExercise) async {
        await write(.deleteSessionExercise(id: entry.id))
    }

    /// A day in the future is refused here; the date picker does not offer one either.
    func setDate(_ date: CalendarDate) async {
        guard date != workout.performedOn, let today, date <= today else { return }
        await change(.performedOn(date))
    }

    /// Blank notes are cleared to `null`.
    func setNotes(_ text: String) async {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let next = trimmed.isEmpty ? nil : trimmed
        guard next != notes else { return }
        await change(.notes(next))
    }

    /// Deletes the whole workout. True when the server confirmed it.
    func delete() async -> Bool {
        await serialized { [self] in
            await performDelete()
        }
    }

    private func performDelete() async -> Bool {
        do {
            _ = try await app.send(.deleteSession(id: workout.id))
            changed = true
            return true
        } catch {
            self.error = error
            return false
        }
    }

    func reload() async {
        do {
            workout = try await app.send(.session(id: workout.id))
        } catch {
            if self.error == nil { self.error = error }
        }
    }

    func clearError() {
        error = nil
    }

    /// Days around `performed_on` searched for the plan: a plan can be started before or after its
    /// day (Heute lists the next six days), and the date can be edited afterwards.
    static let planWindowDays = 14

    /// Finds the plan whose `session_id` is this workout (#228). Offline or without a plan the
    /// detail shows the logged entries alone, as before, so a failure is not reported.
    func loadPlan() async {
        guard case .strength = workout,
              let from = workout.performedOn.adding(days: -Self.planWindowDays),
              let to = workout.performedOn.adding(days: Self.planWindowDays)
        else { return }
        do {
            plan = PlannedEntries.plan(of: workout.id, in: try await app.send(.plans(from: from, to: to)).plans)
        } catch {
            plan = nil
        }
    }

    /// Logged entries merged with the plan exercises that have none.
    var detailEntries: [DetailEntry] {
        guard case .strength(let session) = workout else { return [] }
        return PlannedEntries.merge(session.exercises, plan: plan)
    }

    /// "Nachtragen": adds a planned exercise with its planned sets, appended like any added exercise.
    func addPlanned(_ planned: PlanExercise) async {
        let entry = NewWorkoutExercise(
            exerciseID: planned.exerciseID, notes: nil,
            warmupSets: planned.warmupSets.map { RatedSet(PlannedEntries.newSet($0, timed: planned.isTimed)) },
            sets: planned.sets.map { RatedSet(PlannedEntries.newSet($0, timed: planned.isTimed)) }
        )
        do {
            await write(try .addSessionExercise(sessionID: workout.id, entry))
        } catch {
            self.error = .invalidRequest(error.detail)
        }
    }

    private func currentSet(id: String) -> SetEntry? {
        guard case .strength(let session) = workout else { return nil }
        return session.exercises.lazy.flatMap { $0.allSets }.first { $0.id == id }
    }

    private func currentExercise(id: String) -> WorkoutExercise? {
        guard case .strength(let session) = workout else { return nil }
        return session.exercises.first { $0.id == id }
    }

    /// Applies a set change to the latest stored copy of that set when its turn in the write
    /// queue comes, so an earlier weight edit is not overwritten by a later reps edit (#43).
    private func editSet(_ setID: String, _ change: @escaping @MainActor (SetEntry) -> SetUpdate?) async {
        await serialized { [self] in
            guard let current = currentSet(id: setID), let update = change(current) else { return }
            await updateSetPayload(setID: setID, set: update.set, warmup: update.warmup ?? current.warmup)
        }
    }

    private func updateSetPayload(setID: String, set: NewSet, warmup: Bool) async {
        do {
            await performWrite(try .updateSet(id: setID, set, warmup: warmup))
        } catch {
            self.error = .invalidRequest(error.detail)
        }
    }

    private func appendSetPayload(entryID: String, set: NewSet, warmup: Bool) async {
        do {
            await performWrite(try .appendSet(entryID: entryID, set, warmup: warmup))
        } catch {
            self.error = .invalidRequest(error.detail)
        }
    }

    private func change(_ change: WorkoutChange) async {
        do {
            await write(try .updateSession(id: workout.id, change))
        } catch {
            self.error = .invalidRequest(error.detail)
        }
    }

    func fail(_ error: APIError) {
        self.error = error
    }

    /// Runs one write at a time in call order. `saving` stays true while any write is queued.
    private func serialized<Result>(_ operation: @MainActor () async -> Result) async -> Result {
        pendingWrites += 1
        saving = true
        await acquireWrite()
        let result = await operation()
        releaseWrite()
        pendingWrites -= 1
        saving = pendingWrites > 0
        return result
    }

    private func acquireWrite() async {
        guard writing else {
            writing = true
            return
        }
        await withCheckedContinuation { continuation in
            writeWaiters.append(continuation)
        }
    }

    private func releaseWrite() {
        if writeWaiters.isEmpty {
            writing = false
        } else {
            writeWaiters.removeFirst().resume()
        }
    }

    /// Sends one write, then reloads whether it worked or not.
    private func performWrite<Response>(_ endpoint: Endpoint<Response>) async {
        do {
            _ = try await app.send(endpoint)
            changed = true
        } catch {
            self.error = error
        }
        await reload()
    }

    /// Sends one write through the editor's queue, then reloads whether it worked or not.
    func write<Response>(_ endpoint: Endpoint<Response>) async {
        await serialized { [self] in
            await performWrite(endpoint)
        }
    }
}

extension CalendarDate {
    /// Noon of this day in `timeZone`, for a `DatePicker`; noon survives a DST shift either way.
    func noon(in timeZone: TimeZone = .current) -> Date? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        return calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12))
    }
}
