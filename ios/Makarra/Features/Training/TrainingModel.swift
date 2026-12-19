import Foundation
import Observation

/// The Kraft tab: this week's plans, the live workout, and the rest timer.
@MainActor
@Observable
final class TrainingModel {
    enum Phase: Equatable {
        case loading
        case loaded(today: [Plan], upcoming: [Plan])
        case failed(APIError)
    }

    private(set) var phase: Phase = .loading
    private(set) var draft: WorkoutDraft?
    /// Bar and plates for the barbell hints (ADR-029); the last profile answer, so live shows offline.
    private(set) var plateSettings = PlateSettingsStore.load()
    private(set) var finishing = false
    var finishError: APIError?
    /// The workout the last finish saved, until the Kraft tab's "Gespeichert" row is closed. It
    /// offers "Als Vorlage speichern" (ADR-006).
    var finished: StrengthWorkout?
    /// Start to "Training beenden" of `finished`, for the share photo (ADR-007); nil for a draft
    /// saved before start times existed. The API stores no duration.
    private(set) var finishedDurationSeconds: Int?
    /// A failed skip or delete on a plan card.
    private(set) var planError: APIError?
    /// A finish whose session was saved but whose plan could not be marked done. The draft is gone,
    /// so the Kraft tab offers a retry instead of the "Nicht gespeichert" alert (#128).
    private(set) var unmarkedPlan: UnmarkedPlan?

    struct UnmarkedPlan: Equatable, Identifiable {
        let planID: String
        let sessionID: String
        /// Exercises this workout swapped out (issue #276); empty keeps the request as before.
        var swappedExerciseIDs: [String] = []

        var id: String { planID }
    }

    /// The last draft write did not reach the disk, so a crash would lose the workout (#134). The
    /// draft on screen is intact; the next edit or `retryDraftSave()` writes it again.
    private(set) var draftSaveFailed = false

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let store: any DraftStore
    @ObservationIgnored let notifier: any RestNotifier
    @ObservationIgnored let now: @Sendable () -> Date
    @ObservationIgnored private let activity: any RestActivityController
    @ObservationIgnored private let defaultRest: @MainActor () -> Int
    @ObservationIgnored let health: HealthSync
    @ObservationIgnored private let session: WorkoutSessionLink
    @ObservationIgnored private let feedback: any RestFeedback
    @ObservationIgnored private let cues: @MainActor () -> RestCues
    @ObservationIgnored private let warmups: @MainActor () -> Bool
    @ObservationIgnored let announce: @MainActor (String) -> Void
    @ObservationIgnored private let sleep: @Sendable (Duration) async throws -> Void
    @ObservationIgnored private let watch: any WatchMirror
    @ObservationIgnored private let watchStarter: any WatchWorkoutStarter
    /// The recorder choice of the last start: waits for the watch, falls back to the phone.
    @ObservationIgnored private var choosing: Task<Void, Never>?
    @ObservationIgnored private var choosingAttempt: UUID?
    @ObservationIgnored private var activitySync: Task<Void, Never>?
    @ObservationIgnored private var prefilling: Task<Void, Never>?
    @ObservationIgnored private var restWatch: (end: Date, task: Task<Void, Never>)?
    @ObservationIgnored private var stopwatchCue: (at: Date, task: Task<Void, Never>)?

    /// A rest end noticed later than this was missed while the app was suspended; the
    /// notification rang then, so the cues stay quiet.
    static let lateCueLimit: TimeInterval = 3

    init(
        app: LoginState,
        store: any DraftStore = FileDraftStore(),
        notifier: any RestNotifier = SystemRestNotifier(),
        activity: any RestActivityController = SystemRestActivity(),
        now: @escaping @Sendable () -> Date = { Date() },
        defaultRest: @escaping @MainActor () -> Int = { RestPreference.seconds() },
        health: HealthSync? = nil,
        session: any WorkoutSessionController = SystemWorkoutSession.shared,
        feedback: any RestFeedback = SystemRestFeedback.shared,
        cues: @escaping @MainActor () -> RestCues = { RestCuePreference.cues() },
        warmups: @escaping @MainActor () -> Bool = { WarmupPreference.isOn() },
        announce: @escaping @MainActor (String) -> Void = { VoiceOverAnnouncer.post($0) },
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        watch: (any WatchMirror)? = nil,
        watchStarter: (any WatchWorkoutStarter)? = nil
    ) {
        self.app = app
        self.store = store
        self.notifier = notifier
        self.now = now
        self.activity = activity
        self.defaultRest = defaultRest
        self.health = health ?? HealthSync(app: app)
        self.session = WorkoutSessionLink(session)
        self.feedback = feedback
        self.cues = cues
        self.warmups = warmups
        self.announce = announce
        self.sleep = sleep
        self.watch = watch ?? PhoneWatchLink.shared
        self.watchStarter = watchStarter ?? SystemWatchStarter.shared
        draft = store.load()
        if var repaired = draft, repaired.repairWatchValues() {
            draft = repaired
            try? store.save(repaired)
        }
        self.session.recover(hasDraft: draft != nil)
        watchRest(draft?.rest.endsAt)
        watchStopwatch(draft?.stopwatch)
        self.watch.sync(draft)
    }

    /// Waits until the recorder is chosen and a Health session start or recovery has settled.
    func settleSession() async {
        await choosing?.value
        await session.settle()
    }

    /// Waits until the running rest watch has fired or was cancelled.
    func settleRest() async {
        let watch = restWatch?.task
        await watch?.value
    }

    /// Waits until the stopwatch's target cue has played or was cancelled.
    func settleStopwatch() async {
        let cue = stopwatchCue?.task
        await cue?.value
    }

    /// Waits until the Live Activity reflects the latest draft.
    func settleActivity() async {
        await activitySync?.value
    }

    /// Today's plans and the next six days.
    func load() async {
        guard let today = CalendarDate.today(now: now()), let end = today.adding(days: 6) else {
            phase = .failed(.invalidRequest("no calendar date"))
            return
        }
        if let profile = try? await app.send(.profile) {
            plateSettings = profile.plateSettings
            PlateSettingsStore.save(profile.plateSettings)
        }
        do {
            let plans = try await app.send(.plans(from: today, to: end)).plans
            phase = .loaded(today: plans.filter { $0.plannedOn == today }, upcoming: plans.filter { $0.plannedOn > today })
        } catch {
            phase = .failed(error)
        }
    }

    func start(plan: Plan) {
        guard draft == nil, let today = CalendarDate.today(now: now()) else { return }
        var next = WorkoutDraft.from(plan: plan, performedOn: today, clientRequestID: Self.newRequestID())
        if warmups() { next.suggestMissingWarmups() }
        begin(next)
        prefillWeights()
    }

    func startFree() {
        guard draft == nil, let today = CalendarDate.today(now: now()) else { return }
        begin(WorkoutDraft.free(performedOn: today, clientRequestID: Self.newRequestID()))
    }

    /// Starts a free workout pre-filled with a built session (issue #285), the normal live path.
    func start(with exercises: [any ExerciseRow]) {
        guard draft == nil, let today = CalendarDate.today(now: now()) else { return }
        var next = WorkoutDraft.free(performedOn: today, clientRequestID: Self.newRequestID())
        let rest = defaultRest()
        next.exercises = exercises.map { draftExercise($0, rest: rest) }
        begin(next)
        prefillWeights()
    }

    func addExercise<Row: ExerciseRow>(_ exercise: Row) {
        guard var current = draft else { return }
        current.exercises.append(draftExercise(exercise, rest: defaultRest()))
        update(current)
        prefillWeights()
    }

    /// One exercise as the live workout starts it: three sets, a hold for a time exercise, one
    /// interval for cardio.
    private func draftExercise<Row: ExerciseRow>(_ exercise: Row, rest: Int) -> WorkoutDraft.DraftExercise {
        let timed = exercise.kind == .strength && exercise.measure == .time
        let sets = exercise.kind == .cardio ? [.cardioStarter()] : (0..<3).map { _ in
            timed ? .holdStarter(restSeconds: rest) : WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: nil, restSeconds: rest, done: false)
        }
        return .init(id: UUID(), exerciseID: exercise.id, name: exercise.displayName, notes: nil, sets: sets, equipmentRaw: exercise.equipmentRaw)
    }

    /// Fills empty work weights from each exercise's progression hint (#125), the load the
    /// Kraft tab suggests. Offline or without history the sets stay empty, as before.
    private func prefillWeights() {
        guard let current = draft else { return }
        let targets = current.exercisesNeedingWeight.map { (id: $0.id, exerciseID: $0.exerciseID) }
        guard !targets.isEmpty else { return }
        let previous = prefilling
        let requestID = current.clientRequestID
        prefilling = Task { [weak self] in
            await previous?.value
            for target in targets {
                guard let self else { return }
                guard let kg = try? await app.send(.progression(exerciseID: target.exerciseID)).suggestion.suggestedWeightKg,
                      var latest = draft, latest.clientRequestID == requestID
                else { continue }
                latest.prefill(exerciseID: target.id, weightKg: kg)
                if latest != draft { update(latest) }
            }
        }
    }

    /// Waits until the running weight prefill has finished.
    func settlePrefill() async {
        await prefilling?.value
    }

    func addWorkSet(exerciseID: UUID) {
        edit { $0.addWorkSet(exerciseID: exerciseID) }
    }

    /// Swaps the exercise of the running workout for a similar one (issue #276). Only the draft
    /// changes; the plan keeps its exercise and its progression.
    func swapExercise<Row: ExerciseRow>(exerciseID: UUID, to exercise: Row) {
        edit { $0.swapExercise(exerciseID: exerciseID, to: exercise) }
    }

    func copyPrevious(exerciseID: UUID, setID: UUID) {
        edit { $0.copyPrevious(exerciseID: exerciseID, setID: setID) }
    }

    /// ± one weight step (`WeightInput.step`) on a set's weight; an empty weight counts from 0.
    func stepWeight(by delta: Double, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        let set = current.exercises[path.exercise].sets[path.set]
        current.exercises[path.exercise].sets[path.set].weightKg = WeightInput.stepped(set.weightKg, by: delta)
        update(current)
    }

    /// Applies one edit from `WorkoutDraft+Edits.swift` to the running draft and saves it.
    func edit(_ change: (inout WorkoutDraft) -> Void) {
        guard var current = draft else { return }
        change(&current)
        update(current)
    }

    /// Checking a set off starts what `WorkoutFlow.after` says: its rest or, inside a superset
    /// round, nothing but the next member (ADR-012). Unchecking leaves a running rest alone. The
    /// set under a running stopwatch is checked off by stopping it.
    /// `date` is when the set was checked off, now unless a watch tap arrives late.
    func toggleSet(exerciseID: UUID, setID: UUID, at date: Date? = nil) async {
        if draft?.stopwatch?.setID == setID { return await stopStopwatch(at: date) }
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].done.toggle()
        guard current.exercises[path.exercise].sets[path.set].done else { return update(current) }
        current.seedNextWeight(after: SetPath(exercise: path.exercise, set: path.set))
        let after = current.after(SetPath(exercise: path.exercise, set: path.set))
        current.startCountdown(after, now: date ?? now())
        update(current)
        let next = current.nextSetName ?? current.exercises[path.exercise].name
        if after == .next {
            await notifier.cancel()
            announce(String(localized: "Weiter mit \(next)"))
        } else if let end = current.rest.endsAt, end > now(), current.recorder != .watch {
            // A recording watch buzzes at the wrist; a notification would buzz it twice.
            await notifier.schedule(at: end, title: current.rest.notificationTitle, body: next)
        }
    }

    /// "Start" on a time or cardio set: the stopwatch counts up from `date`, now unless a watch
    /// tap arrives late (issue #93). A running rest ends; the notification rings at the target
    /// while the app is suspended.
    func startStopwatch(exerciseID: UUID, setID: UUID, at date: Date? = nil) async {
        guard var current = draft, current.startStopwatch(exerciseID: exerciseID, setID: setID, now: date ?? now()) else { return }
        update(current)
        await notifier.cancel()
        let name = current.exercises.first { $0.id == exerciseID }?.name ?? current.title
        if let target = current.stopwatch?.targetAt, target > now(), current.recorder != .watch {
            await notifier.schedule(at: target, title: String(localized: "Zeit erreicht"), body: name)
        }
    }

    /// "Stopp" at `date`: the seconds counted up to then go into the set, which is checked off and
    /// starts its rest from then. A replayed watch tap so keeps the time measured on the watch.
    func stopStopwatch(at date: Date? = nil) async {
        let stoppedAt = date ?? now()
        guard var current = draft, let stopped = current.stopStopwatch(now: stoppedAt) else { return }
        update(current)
        await notifier.cancel()
        await toggleSet(exerciseID: stopped.exerciseID, setID: stopped.setID, at: stoppedAt)
    }

    /// The gong and haptic at the stopwatch's target, once; the stopwatch keeps counting. A
    /// target noticed too late, after the app was suspended, stays quiet like a late rest end.
    func stopwatchReached(startedAt: Date) async {
        guard var current = draft, var running = current.stopwatch, running.startedAt == startedAt, !running.cued,
              let target = running.targetAt
        else { return }
        running.cued = true
        current.stopwatch = running
        update(current)
        var chosen = cues()
        if current.recorder == .watch { chosen.haptic = false }
        guard !chosen.isEmpty, now().timeIntervalSince(target) <= Self.lateCueLimit else { return }
        await feedback.play(chosen)
    }

    /// The seconds of a time set before its stopwatch runs; a cardio set uses `setInterval`.
    func setHold(_ seconds: Int, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID),
              current.exercises[path.exercise].sets[path.set].hold != nil
        else { return }
        current.exercises[path.exercise].sets[path.set].hold = min(max(seconds, 1), WorkoutDraft.Stopwatch.maxSeconds)
        update(current)
    }

    func setReps(_ reps: Int, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].reps = SetLimits.reps(reps)
        update(current)
    }

    /// ± `delta` reps on a set, kept inside the shared Worker bounds (#11). A restored out-of-range
    /// value is pulled back in by the first step, so it can be repaired before finishing.
    func stepReps(by delta: Int, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        let reps = SetLimits.reps(current.exercises[path.exercise].sets[path.set].reps + delta)
        guard reps != current.exercises[path.exercise].sets[path.set].reps else { return }
        current.exercises[path.exercise].sets[path.set].reps = reps
        update(current)
    }

    /// The set weight within the shared Worker bounds (#11); nil keeps the set bodyweight.
    func setWeight(_ weight: Double?, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        if let weight {
            guard weight.isFinite else { return }
            current.exercises[path.exercise].sets[path.set].weightKg = SetLimits.weightKg(weight)
        } else {
            current.exercises[path.exercise].sets[path.set].weightKg = nil
        }
        update(current)
    }

    /// Set type, RPE or RIR of a set (issue #288); a nil rating clears it, normal is no set type.
    func setSetType(_ type: SetType, exerciseID: UUID, setID: UUID) {
        editSet(exerciseID: exerciseID, setID: setID) { $0.setType = type == .normal ? nil : type }
    }

    func setRPE(_ rpe: Double?, exerciseID: UUID, setID: UUID) {
        editSet(exerciseID: exerciseID, setID: setID) { $0.rpe = rpe }
    }

    func setRIR(_ rir: Int?, exerciseID: UUID, setID: UUID) {
        editSet(exerciseID: exerciseID, setID: setID) { $0.rir = rir }
    }

    private func editSet(exerciseID: UUID, setID: UUID, _ change: (inout WorkoutDraft.DraftSet) -> Void) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        change(&current.exercises[path.exercise].sets[path.set])
        update(current)
    }

    /// Changes the duration or level of a cardio set; a strength set is left alone.
    func setInterval(_ interval: CardioInterval, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID),
              current.exercises[path.exercise].sets[path.set].cardio != nil
        else { return }
        current.exercises[path.exercise].sets[path.set].cardio = interval
        update(current)
    }

    func skipRest() async {
        guard var current = draft else { return }
        current.rest.skip()
        update(current)
        await notifier.cancel()
    }

    /// Ends the rest the model waited for and plays the cues once. A newer rest is left running,
    /// and a rest noticed too late, after the app was suspended, ends without cues.
    func restElapsed(endingAt end: Date) async {
        guard var current = draft, current.rest.endsAt == end else { return }
        current.rest.skip()
        update(current)
        var chosen = cues()
        // The watch plays the haptic; the phone keeps its gong (ADR-014).
        if current.recorder == .watch { chosen.haptic = false }
        guard !chosen.isEmpty, now().timeIntervalSince(end) <= Self.lateCueLimit else { return }
        await feedback.play(chosen)
    }

    /// Posts the completed sets once, then marks the plan done. A failed post keeps the draft for a
    /// retry through `client_request_id`. Once the post succeeded the draft is cleared either way; a
    /// failed plan update is kept in `unmarkedPlan` for `retryPlanCompletion()`, which is idempotent.
    func finish() async {
        await choosing?.value
        guard var current = draft, current.canFinish, !finishing else { return }
        if current.repairWatchValues() { update(current) }
        guard let body = current.newWorkout() else { return }
        finishing = true
        defer { finishing = false }

        let create: Endpoint<Workout>
        do {
            create = try .createSession(body)
        } catch {
            finishError = .invalidRequest(error.detail)
            return
        }
        let workout: Workout
        do {
            workout = try await app.send(create)
        } catch {
            finishError = error
            return
        }
        if let planID = current.planID {
            let swapped = current.exercises.compactMap(\.replacesExerciseID).reduce(into: [String]()) { unique, id in
                if !unique.contains(id) { unique.append(id) }
            }
            let pending = UnmarkedPlan(planID: planID, sessionID: workout.id, swappedExerciseIDs: swapped)
            if await !markDone(pending) { unmarkedPlan = pending }
        }
        if current.recorder == .watch {
            let endedAt = now()
            watch.end(
                WatchEnding(clientRequestID: current.clientRequestID, outcome: .saved, at: endedAt),
                fallback: WatchFallbackRecord(
                    workout: current.clientRequestID,
                    start: Self.exportStart(startedAt: current.startedAt, end: endedAt, cardioSeconds: current.cardioSeconds),
                    end: endedAt
                )
            )
        }
        update(nil)
        if case .strength(let saved) = workout {
            finished = saved
            finishedDurationSeconds = current.startedAt.map { max(0, Int(now().timeIntervalSince($0))) }
        }
        await notifier.cancel()
        await saveToHealth(current)
        await load()
    }

    /// Marks the plan of a saved workout done again after `finish()` could not. Takes the pending
    /// plan, because the alert clears `unmarkedPlan` before its button runs.
    func retryPlanCompletion(_ pending: UnmarkedPlan) async {
        unmarkedPlan = nil
        if await !markDone(pending) { unmarkedPlan = pending }
        await load()
    }

    func dismissUnmarkedPlan() {
        unmarkedPlan = nil
    }

    private func markDone(_ pending: UnmarkedPlan) async -> Bool {
        do {
            _ = try await app.send(try encoded { () throws(UnencodableBody) in
                try .completePlan(id: pending.planID, sessionID: pending.sessionID, swappedExerciseIDs: pending.swappedExerciseIDs)
            })
            return true
        } catch {
            return false
        }
    }

    /// Marks the plan skipped, then reloads the week so the card shows the server's status.
    func skip(plan: Plan) async {
        let skip: Endpoint<Plan>
        do {
            skip = try .skipPlan(id: plan.id)
        } catch {
            planError = .invalidRequest(error.detail)
            return
        }
        do {
            _ = try await app.send(skip)
        } catch {
            planError = error
        }
        await load()
    }

    func delete(plan: Plan) async {
        do {
            _ = try await app.send(.deletePlan(id: plan.id))
        } catch {
            planError = error
        }
        await load()
    }

    func clearPlanError() {
        planError = nil
    }

    func discard() async {
        await choosing?.value
        if let current = draft, current.recorder == .watch {
            watch.end(WatchEnding(clientRequestID: current.clientRequestID, outcome: .discarded, at: now()))
        }
        update(nil)
        await notifier.cancel()
        await session.discard()
    }

    /// Exactly one recorder per workout (ADR-014): none without Health, the watch when its app can
    /// record, else this phone. The watch gets `WatchWorkoutStarter.start`'s time to mirror its
    /// session; without it the phone records from the draft's start, as before.
    private func begin(_ draft: WorkoutDraft) {
        var next = draft
        let start = now()
        next.startedAt = start
        guard health.isConnected(.workouts) else {
            next.recorder = .off
            return update(next)
        }
        guard watchStarter.isAvailable else {
            next.recorder = .phone
            update(next)
            return session.start(at: start)
        }
        next.recorder = .watch
        update(next)
        let starter = watchStarter
        let id = next.clientRequestID
        let attempt = UUID()
        choosingAttempt = attempt
        choosing = Task { [weak self] in
            let mirrored = await starter.start(workout: id)
            guard let self, self.choosingAttempt == attempt, !Task.isCancelled else { return }
            guard !mirrored, var current = self.draft, current.clientRequestID == id else { return }
            // The snapshot now says `.phone`; a watch session arriving late discards itself.
            current.recorder = .phone
            update(current)
            session.start(at: start)
        }
    }

    /// The live session saves the workout when one ran; otherwise the one-shot export does.
    /// A failed session save falls back to the export, so Health still gets the workout. A
    /// recording watch saves its own workout once it hears `.saved`, so the phone writes nothing.
    private func saveToHealth(_ draft: WorkoutDraft) async {
        await choosing?.value
        guard draft.recorder != .watch else { return }
        let end = now()
        if await session.finish(at: end, syncIdentifier: draft.clientRequestID) { return }
        let start = Self.exportStart(startedAt: draft.startedAt, end: end, cardioSeconds: draft.cardioSeconds)
        await health.exportStrength(start: start, end: end, syncIdentifier: draft.clientRequestID)
    }

    /// The workout starts when the draft did; cardio happens after that, so it is inside. A draft
    /// without a start, saved before that field existed, still spans its logged cardio time.
    static func exportStart(startedAt: Date?, end: Date, cardioSeconds: Int) -> Date {
        let cardioStart = end.addingTimeInterval(-TimeInterval(cardioSeconds))
        return min(startedAt ?? cardioStart, cardioStart)
    }

    /// One task per rest end. It also fires while the app runs in the background, which the
    /// Health workout session allows; a suspended app gets the notification instead.
    private func watchRest(_ end: Date?) {
        guard restWatch?.end != end else { return }
        restWatch?.task.cancel()
        restWatch = nil
        guard let end else { return }
        let delay = end.timeIntervalSince(now())
        let sleep = sleep
        // Weak, because SwiftUI may build and drop extra models; a dropped one must stay quiet.
        let task = Task { [weak self] in
            try? await sleep(.seconds(max(0, delay)))
            guard !Task.isCancelled, let self else { return }
            // Forgotten before the rest ends, so ending it does not cancel this task.
            restWatch = nil
            await restElapsed(endingAt: end)
        }
        restWatch = (end, task)
    }

    /// One task per stopwatch target, like `watchRest`; a cued or stopped stopwatch has none.
    private func watchStopwatch(_ running: WorkoutDraft.Stopwatch?) {
        let target = running.flatMap { $0.cued ? nil : $0.targetAt }
        guard stopwatchCue?.at != target else { return }
        stopwatchCue?.task.cancel()
        stopwatchCue = nil
        guard let target, let startedAt = running?.startedAt else { return }
        let delay = target.timeIntervalSince(now())
        let sleep = sleep
        let task = Task { [weak self] in
            try? await sleep(.seconds(max(0, delay)))
            guard !Task.isCancelled, let self else { return }
            stopwatchCue = nil
            await stopwatchReached(startedAt: startedAt)
        }
        stopwatchCue = (target, task)
    }

    /// Writes the draft on screen again, for example when the app becomes active.
    func retryDraftSave() {
        guard draftSaveFailed else { return }
        persist(draft)
    }

    private func persist(_ next: WorkoutDraft?) {
        do {
            try store.save(next)
            draftSaveFailed = false
        } catch {
            draftSaveFailed = true
        }
    }

    func update(_ next: WorkoutDraft?) {
        draft = next
        persist(next)
        watchRest(next?.rest.endsAt)
        watchStopwatch(next?.stopwatch)
        watch.sync(next)
        syncActivity(next)
    }

    /// Chained so the activity sees the drafts in order even when updates come fast.
    private func syncActivity(_ next: WorkoutDraft?) {
        let previous = activitySync
        activitySync = Task {
            await previous?.value
            await self.activity.sync(next)
        }
    }

    private func indices(in draft: WorkoutDraft, exerciseID: UUID, setID: UUID) -> (exercise: Int, set: Int)? {
        guard let exercise = draft.exercises.firstIndex(where: { $0.id == exerciseID }),
              let set = draft.exercises[exercise].sets.firstIndex(where: { $0.id == setID })
        else { return nil }
        return (exercise, set)
    }

    private static func newRequestID() -> String {
        "app-" + UUID().uuidString.lowercased()
    }
}

// MARK: - Lifetime (#221)

extension TrainingModel {
    /// The app became active. A draft the disk refused is written again. Otherwise the file holds
    /// the last draft this model wrote, unless the watch link or the lock-screen skip wrote it
    /// without a model; that newer file wins, so the next edit cannot overwrite a set from the
    /// watch. The Live Activity is synced again either way: `Activity.request` fails while the app
    /// is in the background, so a rest started from the watch with the phone locked gets its
    /// activity now.
    func becameActive() {
        if draftSaveFailed {
            persist(draft)
        } else if var saved = store.load(), saved.clientRequestID == draft?.clientRequestID, saved != draft {
            if saved.repairWatchValues() { try? store.save(saved) }
            return update(saved)
        }
        syncActivity(draft)
    }

    /// Drops what belonged to the signed-out account. The draft stays, as its file always did.
    func signedOut() {
        phase = .loading
        finished = nil
        finishedDurationSeconds = nil
        finishError = nil
        planError = nil
        unmarkedPlan = nil
    }
}

// MARK: - Watch finish (#223)

extension TrainingModel {
    /// "Training beenden" from the watch: the phone button's finish, plan, Health and `.saved`
    /// included, but only for the workout the watch showed. A finish for another or no draft does
    /// nothing. The outcome tells the phone link whether to confirm failure to the watch (#19).
    func finish(fromWatch workout: String) async -> WatchFinishOutcome {
        guard draft?.clientRequestID == workout, draft?.canFinish == true else { return .ignored }
        finishError = nil
        await finish()
        if draft == nil { return .saved }
        if let error = finishError { return .failed(error) }
        return .ignored
    }
}
