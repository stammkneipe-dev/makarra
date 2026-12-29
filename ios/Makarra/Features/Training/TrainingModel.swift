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
    /// The Berlin day `phase` was split on and when; nil until the first successful load.
    @ObservationIgnored private var lastLoad: (day: CalendarDate, at: Date)?
    private(set) var draft: WorkoutDraft?
    /// Bar and plates for the barbell hints (ADR-029); the last profile answer, so live shows offline.
    private(set) var plateSettings: PlateSettings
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
    /// so the Kraft tab offers a retry instead of the "Nicht gespeichert" alert (#128). Stored per
    /// account until the plan is confirmed (#22); "Later" hides the alert but keeps the retry.
    private(set) var unmarkedPlan: UnmarkedPlan?
    /// True while the alert should be shown after a finish; dismissed by "Later" without clearing
    /// `unmarkedPlan`, which stays visible in the Kraft tab until confirmed.
    private(set) var unmarkedPlanPromptVisible = false

    struct UnmarkedPlan: Equatable, Identifiable, Codable {
        let planID: String
        let sessionID: String
        /// Exercises this workout swapped out (issue #276); empty keeps the request as before.
        var swappedExerciseIDs: [String] = []

        var id: String { planID }
    }

    /// The last draft write did not reach the disk, so a crash would lose the workout (#134). The
    /// draft on screen is intact; the next edit or `retryDraftSave()` writes it again. A failed
    /// removal after finish or discard also sets this flag (#15); the Kraft root shows the warning
    /// and retry then, while `pendingRemovalID` stops the stale file resurrecting on relaunch.
    private(set) var draftSaveFailed = false
    /// The inline late-Watch warning in the active workout (#69). It only appears when the
    /// phone records Health for a paired Makarra Watch that missed the start, and the button
    /// reconnects the watch for controls without transferring Health recording.
    enum WatchReconnectState: Equatable {
        case none
        /// The watch missed the start; the phone records and a retry is offered.
        case available
        /// A reconnect attempt is running; repeated taps are ignored.
        case retrying
        /// The last attempt did not launch the watch app; the copy stays neutral about Health.
        case failed
        /// The launch callback reported the watch app opened and the current snapshot was sent;
        /// this does not prove controls connected. The phone still records, and manual retry stays available.
        case opened
    }

    private(set) var watchReconnectState: WatchReconnectState = .none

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
    @ObservationIgnored private let defaults: UserDefaults
    /// The recorder choice of the last start: waits for the watch, falls back to the phone.
    @ObservationIgnored private var choosing: Task<Void, Never>?
    @ObservationIgnored private var choosingAttempt: UUID?
    /// Per plan: one chain of server start and cancel steps, so a cancel always runs before the
    /// restart that follows it. Tasks are cheap to keep for the process lifetime.
    @ObservationIgnored private var planChains: [String: Task<Void, Never>] = [:]
    /// The started_at a start answer gave, by draft, until its cancel reads it back.
    @ObservationIgnored private var startedAtByDraft: [String: Date] = [:]
    /// The persisted cancels were retried once in this process.
    @ObservationIgnored private var cancelsRetried = false
    @ObservationIgnored private var activitySync: Task<Void, Never>?
    @ObservationIgnored private var prefilling: Task<Void, Never>?
    @ObservationIgnored private var restWatch: (end: Date, task: Task<Void, Never>)?
    @ObservationIgnored private var stopwatchCue: (at: Date, task: Task<Void, Never>)?
    /// The signed-in account that owns the live draft; nil in tests and before profile restore.
    @ObservationIgnored private var owner: String?
    /// A draft loaded from disk whose owner is not known yet, or belongs to someone else.
    @ObservationIgnored private var quarantinedDraft: WorkoutDraft?
    /// The request ID of a draft whose file removal failed (#15), hidden across relaunch.
    @ObservationIgnored private var pendingRemovalID: String?
    /// One reconnect at a time; the token makes a late result inert after finish/discard/cancel.
    @ObservationIgnored private var watchReconnectTask: Task<Void, Never>?
    @ObservationIgnored private var watchReconnectToken = UUID()
    @ObservationIgnored private var watchReconnectWorkoutID: String?
    /// Reconnect attempts started automatically by WatchConnectivity reconnects, bounded per workout.
    @ObservationIgnored private var autoWatchReconnects = 0
    static let maxAutoWatchReconnects = 2

    private static let pendingRemovalKey = "training.pendingDraftRemoval"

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
        watchStarter: (any WatchWorkoutStarter)? = nil,
        defaults: UserDefaults = .standard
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
        self.defaults = defaults
        plateSettings = PlateSettingsStore.load(defaults: defaults)
        owner = app.stableAccountIdentity ?? app.profile?.displayName
        pendingRemovalID = defaults.string(forKey: Self.pendingRemovalKey)
        if let saved = store.load() {
            if let savedOwner = saved.owner, savedOwner != owner {
                // Another account's draft, or the owner check has not finished yet (#2).
                quarantinedDraft = saved
            } else if saved.clientRequestID == pendingRemovalID {
                // The removal did not reach disk before the app quit (#15): keep hiding it and
                // offer the same retry warning after relaunch.
                draftSaveFailed = true
            } else {
                var adopted = saved
                var changed = false
                if adopted.owner == nil, let owner {
                    adopted.owner = owner
                    changed = true
                }
                // Values a watch recorded outside the Worker bounds are repaired on restore (#11).
                if adopted.repairWatchValues() { changed = true }
                if changed { try? store.save(adopted) }
                draft = adopted
            }
        }
        self.session.recover(hasDraft: draft != nil)
        watchRest(draft?.rest.endsAt)
        watchStopwatch(draft?.stopwatch)
        self.watch.sync(draft)
        refreshWatchReconnectState()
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
        // The owner of the draft is the server id; on a Worker that does not send it with the
        // profile yet, the export resolves it once.
        _ = await app.resolveAccountIdentity()
        reconcileAccount()
        refreshWatchReconnectState()
        guard let today = CalendarDate.today(now: now()), let end = today.adding(days: 6) else {
            phase = .failed(.invalidRequest("no calendar date"))
            return
        }
        if let profile = try? await app.send(.profile) {
            plateSettings = profile.plateSettings
            PlateSettingsStore.save(profile.plateSettings, defaults: defaults)
        }
        do {
            let plans = try await app.send(.plans(from: today, to: end)).plans
            phase = .loaded(today: plans.filter { $0.plannedOn == today }, upcoming: plans.filter { $0.plannedOn > today })
            lastLoad = (day: today, at: now())
        } catch {
            phase = .failed(error)
        }
        if !cancelsRetried {
            cancelsRetried = true
            await retryPendingPlanCancels()
        }
    }

    /// A successful load older than this is refreshed when the app comes back: the coach or MCP
    /// may have added plans meanwhile.
    static let maxPlanAge: TimeInterval = 60 * 60

    /// The last successful load is out of date. Either the Berlin day moved on, so a plan for the
    /// new day would sit under "Demnächst" and could not start, or it is older than `maxPlanAge`.
    /// False before the first successful load, which `.task` already runs.
    var plansStale: Bool {
        guard let lastLoad else { return false }
        let current = now()
        return CalendarDate.today(now: current) != lastLoad.day || current.timeIntervalSince(lastLoad.at) > Self.maxPlanAge
    }

    func start(plan: Plan) {
        guard draft == nil, let today = CalendarDate.today(now: now()) else { return }
        var next = WorkoutDraft.from(plan: plan, performedOn: today, clientRequestID: Self.newRequestID())
        if warmups() { next.suggestMissingWarmups() }
        begin(next)
        prefillWeights()
        // Marks the unit started for other devices (plan-editing contract). An older Worker
        // answers 404; the workout still runs, so the failure is not surfaced here.
        let draftID = next.clientRequestID
        appendPlanTask(planID: plan.id) { [weak self] in
            guard let self else { return }
            // A queued offline cancel of the same plan would unlock this new start later.
            self.supersedePendingCancels(planID: plan.id)
            guard let startedAt = (try? await self.app.send(.startPlan(id: plan.id)))?.startedAt else { return }
            self.startedAtByDraft[draftID] = startedAt
            // Kept with the draft, so a relaunch can cancel the exact start it saw.
            guard self.draft?.clientRequestID == draftID, var current = self.draft else { return }
            current.planStartedAt = startedAt
            self.update(current)
        }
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
                      var latest = draft, latest.clientRequestID == requestID,
                      // A swap keeps the entry UUID but changes the catalog id (#12); a hint for
                      // the old exercise must not fill the new one's sets.
                      latest.exercises.first(where: { $0.id == target.id })?.exerciseID == target.exerciseID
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
        prefillWeights()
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
            guard draft?.rest.endsAt == end else { return }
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
            guard draft?.stopwatch?.targetAt == target else { return }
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
        guard WorkoutDraft.DraftSet.repsRange.contains(reps),
              var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].reps = reps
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
        if let weight, !WeightInput.range.contains(weight) { return }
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

    /// Skips the running rest. From a lock-screen or widget button, `workoutID` and
    /// `expectedEndsAt` must match the current draft and its rest (#47), so an old button cannot
    /// end a newer rest or cancel a stopwatch's notification.
    func skipRest(workoutID: String? = nil, expectedEndsAt: Date? = nil) async {
        guard var current = draft else { return }
        if let workoutID {
            guard current.clientRequestID == workoutID else { return }
        }
        if let expectedEndsAt {
            guard current.rest.endsAt == expectedEndsAt else { return }
        } else if workoutID != nil {
            return
        }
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
    ///
    /// The first finish attempt freezes the end time (#9) and the submitted payload (#25): edits
    /// during submission are rejected (#8), a retry replays the frozen payload, and newer edits
    /// made before the retry are reconciled onto the saved session afterwards.
    func finish() async {
        await choosing?.value
        guard let existing = draft, existing.canFinish, !finishing else { return }
        if let owner, let draftOwner = existing.owner, owner != draftOwner { return }
        if let problem = existing.validationProblem {
            finishError = .invalidRequest(problem.message)
            return
        }
        finishError = nil
        // A retry still in flight must not hold up saving or discard, and a late result must not
        // resurrect the warning after the workout became submitted (#69).
        cancelWatchReconnect(restoreOffer: true)
        var current = existing
        if current.endedAt == nil {
            current.endedAt = now()
            current.rest.skip()
            current.stopwatch = nil
            draft = current
            persist(current, removedID: nil)
            watchRest(nil)
            watchStopwatch(nil)
            watch.sync(current)
            syncActivity(current)
            // Stop Health collection at the frozen end now; a retry later uploads only (#9).
            if current.recorder == .phone, current.healthSaved != true {
                await choosing?.value
                if await session.finish(at: current.endedAt ?? now(), syncIdentifier: current.clientRequestID) {
                    current.healthSaved = true
                    draft = current
                    persist(current, removedID: nil)
                }
            }
        }
        guard let frozen = current.submitted ?? WorkoutDraft.Submitted(from: current) else { return }
        if current.submitted == nil {
            current.submitted = frozen
            draft = current
            persist(current, removedID: nil)
        }
        finishing = true
        defer { finishing = false }

        let create: Endpoint<Workout>
        do {
            create = try .createSession(frozen.workout)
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
        if let newer = draft, WorkoutDraft.Submitted(from: newer) != frozen {
            do {
                try await reconcile(newer: newer, submitted: frozen, saved: workout)
            } catch {
                finishError = error
                return
            }
        }
        let latest = draft ?? current
        if let planID = latest.planID {
            let swapped = latest.exercises.compactMap(\.replacesExerciseID).reduce(into: [String]()) { unique, id in
                if !unique.contains(id) { unique.append(id) }
            }
            let pending = UnmarkedPlan(planID: planID, sessionID: workout.id, swappedExerciseIDs: swapped)
            if await !markDone(pending) {
                unmarkedPlan = pending
                unmarkedPlanPromptVisible = true
                persistPendingPlan(pending)
            }
        }
        let end = latest.endedAt ?? now()
        if latest.recorder == .watch {
            watch.end(
                WatchEnding(clientRequestID: latest.clientRequestID, outcome: .saved, at: end),
                fallback: WatchFallbackRecord(
                    workout: latest.clientRequestID,
                    start: Self.exportStart(startedAt: latest.startedAt, end: end, cardioSeconds: latest.cardioSeconds),
                    end: end
                )
            )
        }
        update(nil)
        if case .strength(let saved) = workout {
            finished = saved
            finishedDurationSeconds = latest.startedAt.map { max(0, Int(end.timeIntervalSince($0))) }
        }
        await notifier.cancel()
        await saveToHealth(latest)
        await load()
    }

    /// Marks the plan of a saved workout done again after `finish()` could not. Takes the pending
    /// plan, because the alert clears `unmarkedPlan` before its button runs.
    func retryPlanCompletion(_ pending: UnmarkedPlan) async {
        if await markDone(pending) {
            if unmarkedPlan == pending { unmarkedPlan = nil }
            unmarkedPlanPromptVisible = false
            clearPendingPlan()
        } else {
            unmarkedPlan = pending
            persistPendingPlan(pending)
        }
        await load()
    }

    /// "Later": hides the alert but keeps the persistent retry until the plan is confirmed (#22).
    func dismissUnmarkedPlan() {
        unmarkedPlanPromptVisible = false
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

    private var pendingPlanKey: String? {
        guard let owner else { return nil }
        return "training.pendingPlan.\(owner)"
    }

    private func persistPendingPlan(_ pending: UnmarkedPlan) {
        guard let key = pendingPlanKey, let data = try? MakarraJSON.encode(pending) else { return }
        defaults.set(data, forKey: key)
    }

    private func clearPendingPlan() {
        guard let key = pendingPlanKey else { return }
        defaults.removeObject(forKey: key)
    }

    private func loadPendingPlan() {
        guard unmarkedPlan == nil,
              let key = pendingPlanKey,
              let data = defaults.data(forKey: key),
              let pending = try? MakarraJSON.decode(UnmarkedPlan.self, from: data)
        else { return }
        unmarkedPlan = pending
        unmarkedPlanPromptVisible = false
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
        guard !finishing else { return }
        // Do not hold discard behind the 8 s recorder handshake: the cancelled task cannot write
        // the draft or start a session after the draft is gone.
        choosing?.cancel()
        choosing = nil
        choosingAttempt = nil
        cancelWatchReconnect(restoreOffer: false)
        let current = draft
        if let current, current.recorder == .watch {
            watch.end(WatchEnding(clientRequestID: current.clientRequestID, outcome: .discarded, at: now()))
        }
        // Queued before the draft is cleared: a restart of the same plan appends its start after
        // this cancel, so the old lock can never replay over the new one.
        let cancel = current.flatMap(queueCancel)
        update(nil)
        await notifier.cancel()
        await session.discard()
        await cancel?.value
    }

    /// Appends one step to a plan's chain and returns it. Steps of one plan never overlap.
    @discardableResult
    private func appendPlanTask(planID: String, _ work: @escaping @MainActor () async -> Void) -> Task<Void, Never> {
        let previous = planChains[planID]
        let task = Task { @MainActor in
            await previous?.value
            await work()
        }
        planChains[planID] = task
        return task
    }

    /// Queues the cancel of this draft's start, if one is known. Without a started_at (offline,
    /// older Worker, or a start whose answer never arrived) nothing is cancelled: no unbound cancel.
    private func queueCancel(_ current: WorkoutDraft) -> Task<Void, Never>? {
        guard let planID = current.planID else { return nil }
        return appendPlanTask(planID: planID) { [weak self] in
            guard let self else { return }
            let startedAt = self.startedAtByDraft[current.clientRequestID] ?? current.planStartedAt
            self.startedAtByDraft[current.clientRequestID] = nil
            guard let startedAt else { return }
            self.enqueue(PendingPlanCancel(planID: planID, expectedStartedAt: startedAt))
            await self.flushPlanCancels(planID: planID)
        }
    }

    /// A cancel that waits for the network: kept with its expected started_at so a relaunch can
    /// retry it, and dropped once the server took it or answered that the lock changed.
    private struct PendingPlanCancel: Codable, Equatable {
        let planID: String
        let expectedStartedAt: Date
    }

    private static let pendingPlanCancelsKey = "training.pendingPlanCancels"

    private func pendingPlanCancels() -> [PendingPlanCancel] {
        guard let data = defaults.data(forKey: Self.pendingPlanCancelsKey) else { return [] }
        return (try? JSONDecoder().decode([PendingPlanCancel].self, from: data)) ?? []
    }

    private func setPendingPlanCancels(_ list: [PendingPlanCancel]) {
        if list.isEmpty {
            defaults.removeObject(forKey: Self.pendingPlanCancelsKey)
        } else if let data = try? JSONEncoder().encode(list) {
            defaults.set(data, forKey: Self.pendingPlanCancelsKey)
        }
    }

    private func enqueue(_ cancel: PendingPlanCancel) {
        var list = pendingPlanCancels()
        guard !list.contains(cancel) else { return }
        list.append(cancel)
        setPendingPlanCancels(list)
    }

    private func remove(_ cancel: PendingPlanCancel) {
        setPendingPlanCancels(pendingPlanCancels().filter { $0 != cancel })
    }

    /// Drops the queued cancels of a plan that starts again: the server replays the same
    /// started_at, so a later retry would unlock the new session.
    private func supersedePendingCancels(planID: String) {
        let list = pendingPlanCancels()
        let kept = list.filter { $0.planID != planID }
        if kept.count != list.count { setPendingPlanCancels(kept) }
    }

    /// Retries the bound cancels of one plan. A stale `409` is final: a newer start owns the lock.
    /// An offline failure keeps the entry for the next launch.
    private func flushPlanCancels(planID: String) async {
        for cancel in pendingPlanCancels() where cancel.planID == planID {
            guard let endpoint = try? Endpoint<Plan>.cancelPlan(id: cancel.planID, expectedStartedAt: cancel.expectedStartedAt) else {
                remove(cancel)
                continue
            }
            do {
                _ = try await app.send(endpoint)
                remove(cancel)
            } catch {
                switch error {
                case .transport, .unauthorized:
                    return
                case .planConflict(_, _, let reason) where reason == "stale":
                    remove(cancel)
                default:
                    remove(cancel)
                }
            }
        }
    }

    /// Retries every plan's bound cancel, in its chain, after a relaunch.
    func retryPendingPlanCancels() async {
        for planID in Set(pendingPlanCancels().map(\.planID)) {
            await appendPlanTask(planID: planID) { [weak self] in
                await self?.flushPlanCancels(planID: planID)
            }.value
        }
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
        guard draft.recorder != .watch, draft.healthSaved != true else { return }
        let end = draft.endedAt ?? now()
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

    /// Writes the draft on screen again, for example when the app becomes active. After a failed
    /// removal (#15) `draft` is nil and this retries deleting the stale file.
    func retryDraftSave() {
        guard draftSaveFailed else { return }
        persist(draft, removedID: draft == nil ? pendingRemovalID : nil)
    }

    private func persist(_ next: WorkoutDraft?, removedID: String?) {
        do {
            try store.save(next)
            draftSaveFailed = false
            if removedID != nil || next == nil {
                pendingRemovalID = nil
                defaults.removeObject(forKey: Self.pendingRemovalKey)
            }
        } catch {
            draftSaveFailed = true
            if let removedID {
                pendingRemovalID = removedID
                if owner != nil { defaults.set(removedID, forKey: Self.pendingRemovalKey) }
            }
        }
    }

    func update(_ next: WorkoutDraft?) {
        // While a finish is in flight the submitted draft is frozen (#8): phone and Watch edits
        // are rejected rather than acknowledged and then thrown away with the cleared draft.
        if finishing, next != nil { return }
        var next = next
        if let owner, next != nil {
            next?.owner = owner
        }
        // Editing after a failed finish resumes collection; the frozen end time is dropped (#9).
        if next != nil, next?.endedAt != nil { next?.endedAt = nil }
        let leavingID = next == nil ? draft?.clientRequestID : nil
        draft = next
        persist(next, removedID: leavingID)
        watchRest(next?.rest.endsAt)
        watchStopwatch(next?.stopwatch)
        watch.sync(next)
        refreshWatchReconnectState()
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
        reconcileAccount()
        if draftSaveFailed {
            persist(draft, removedID: draft == nil ? pendingRemovalID : nil)
        } else if var saved = store.load(), saved.clientRequestID == draft?.clientRequestID, saved != draft {
            if saved.repairWatchValues() { try? store.save(saved) }
            return update(saved)
        }
        refreshWatchReconnectState()
        syncActivity(draft)
    }

    /// Drops what belonged to the signed-out account and detaches every timer, Watch mirror and
    /// Live Activity (#2). The owned draft stays on disk tagged with its owner and is shown again
    /// only after that account signs back in.
    func signedOut() {
        if let current = draft {
            var tagged = current
            tagged.owner = owner ?? tagged.owner
            draft = tagged
            persist(tagged, removedID: nil)
        }
        detachTimersAndSurfaces()
        draft = nil
        quarantinedDraft = nil
        owner = nil
        unmarkedPlanPromptVisible = false
        phase = .loading
        finished = nil
        finishedDurationSeconds = nil
        finishError = nil
        planError = nil
        unmarkedPlan = nil
        let session = self.session
        let notifier = self.notifier
        Task {
            await notifier.cancel()
            await session.discard()
        }
    }

    private func detachTimersAndSurfaces() {
        choosing?.cancel()
        choosing = nil
        cancelWatchReconnect(restoreOffer: false)
        watchReconnectWorkoutID = nil
        autoWatchReconnects = 0
        watchReconnectState = .none
        prefilling?.cancel()
        prefilling = nil
        watchRest(nil)
        watchStopwatch(nil)
        watch.sync(nil)
        syncActivity(nil)
    }

    /// Resumes a draft only when it belongs to the signed-in account (#2), quarantining one that
    /// belongs to another account. Also restores a pending plan completion for this account (#22).
    ///
    /// The owner is the stable server user id. A draft stamped before that id existed carries the
    /// display name instead; it counts as this account only while the name still matches, and is
    /// restamped with the id in the same pass, so a later rename cannot lose it again.
    private func reconcileAccount() {
        guard let profile = app.profile else { return }
        let stable = app.stableAccountIdentity
        let current = stable ?? profile.displayName
        let legacyName = profile.displayName
        // Only a known stable id makes the display name a legacy stamp; without it the name is
        // still the best owner this Worker can offer.
        let legacyIsCurrent = stable != nil && legacyName != current
        func isLegacy(_ saved: String) -> Bool { legacyIsCurrent && saved == legacyName }

        if owner != current, let saved = draft, let savedOwner = saved.owner,
           savedOwner != current, !isLegacy(savedOwner) {
            try? store.quarantine(owner: savedOwner)
            detachTimersAndSurfaces()
            draft = nil
        }
        if let saved = quarantinedDraft {
            quarantinedDraft = nil
            if saved.owner == current || saved.owner.map(isLegacy) == true {
                adopt(saved, owner: current)
            } else if let savedOwner = saved.owner {
                try? store.quarantine(owner: savedOwner)
            }
        }
        if draft == nil, let restored = try? store.restoreQuarantined(owner: current) {
            if restored.clientRequestID == pendingRemovalID {
                draftSaveFailed = true
            } else {
                adopt(restored, owner: current)
            }
        }
        // A quarantine written before the stable id is filed under the display name.
        if draft == nil, legacyIsCurrent, let restored = try? store.restoreQuarantined(owner: legacyName) {
            if restored.owner == nil || restored.owner == legacyName {
                adopt(restored, owner: current)
            } else if let savedOwner = restored.owner {
                try? store.quarantine(owner: savedOwner)
            }
        }
        owner = current
        if var stamped = draft, stamped.owner != current {
            stamped.owner = current
            draft = stamped
            persist(stamped, removedID: nil)
        }
        loadPendingPlan()
    }

    /// Takes a draft back as this account's and restamps its owner, so the migration happens once.
    private func adopt(_ saved: WorkoutDraft, owner current: String) {
        var adopted = saved
        adopted.owner = current
        draft = adopted
        persist(adopted, removedID: nil)
        watchRest(adopted.rest.endsAt)
        watchStopwatch(adopted.stopwatch)
        watch.sync(adopted)
        refreshWatchReconnectState()
        syncActivity(adopted)
    }
}

// MARK: - Late Watch connection (#69)

extension TrainingModel {
    /// The instruction only applies while this phone is the sole Health recorder and a paired
    /// Makarra Watch app exists. A watch that already records (recorder == .watch) shows no
    /// warning even when pulse or reachability is missing; neither WatchConnectivity reachability
    /// nor pulse is used to infer a link failure.
    private var canReconnectWatch: Bool {
        guard let current = draft, current.recorder == .phone, health.isConnected(.workouts) else { return false }
        return watchStarter.isAvailable
    }

    /// Keeps the warning in step with the draft without claiming anything from reachability.
    func refreshWatchReconnectState() {
        guard let current = draft else {
            cancelWatchReconnect(restoreOffer: false)
            watchReconnectWorkoutID = nil
            autoWatchReconnects = 0
            watchReconnectState = .none
            return
        }
        if watchReconnectWorkoutID != current.clientRequestID {
            cancelWatchReconnect(restoreOffer: false)
            watchReconnectWorkoutID = current.clientRequestID
            autoWatchReconnects = 0
            watchReconnectState = canReconnectWatch ? .available : .none
            return
        }
        guard canReconnectWatch else {
            cancelWatchReconnect(restoreOffer: false)
            watchReconnectState = .none
            return
        }
        guard watchReconnectTask == nil else { return }
        switch watchReconnectState {
        case .failed, .opened:
            break
        case .none, .available, .retrying:
            watchReconnectState = .available
        }
    }

    /// The native "Watch erneut verbinden" action. It wakes the watch app and sends the current
    /// snapshot while the phone remains the Health recorder; repeated taps while one attempt runs
    /// are ignored. A later manual retry stays available after a launch-only result.
    func reconnectWatch() {
        guard canReconnectWatch, watchReconnectTask == nil else { return }
        switch watchReconnectState {
        case .available, .failed, .opened:
            startWatchReconnect()
        case .none, .retrying:
            break
        }
    }

    /// WatchConnectivity connected again. A bounded auto retry wakes the watch app for the active
    /// workout; it never runs repeatedly without bound and never switches the Health recorder.
    func watchConnectionBecameAvailable() {
        refreshWatchReconnectState()
        guard canReconnectWatch, !finishing, watchReconnectTask == nil,
              autoWatchReconnects < Self.maxAutoWatchReconnects
        else { return }
        switch watchReconnectState {
        case .available, .failed:
            autoWatchReconnects += 1
            startWatchReconnect()
        case .none, .retrying, .opened:
            break
        }
    }

    /// Waits until an in-flight reconnect attempt finishes, for tests and lifecycle settlement.
    func settleWatchReconnect() async {
        await watchReconnectTask?.value
    }

    /// Cancels an in-flight retry without waiting for the system callback. Changing the token makes
    /// every later launch result inert; the card state is restored only when asked (failed finish).
    func cancelWatchReconnect(restoreOffer: Bool) {
        watchReconnectToken = UUID()
        watchReconnectTask?.cancel()
        watchReconnectTask = nil
        if watchReconnectState == .retrying {
            watchReconnectState = restoreOffer && canReconnectWatch ? .available : .none
        }
    }

    private func startWatchReconnect() {
        guard let current = draft, current.clientRequestID == watchReconnectWorkoutID,
              current.recorder == .phone, canReconnectWatch
        else { return }
        let workout = current.clientRequestID
        let token = UUID()
        watchReconnectToken = token
        watchReconnectState = .retrying
        let starter = watchStarter
        watchReconnectTask = Task { [weak self] in
            let launched = await starter.reconnect(workout: workout)
            guard let self, self.watchReconnectToken == token else { return }
            self.watchReconnectTask = nil
            guard let latest = self.draft, latest.clientRequestID == workout,
                  latest.recorder == .phone, self.canReconnectWatch
            else {
                self.refreshWatchReconnectState()
                return
            }
            if launched {
                // Launched means only that the watch app opened; it does not prove controls
                // connected. The phone still records Health and sends the current snapshot so the
                // watch can show controls and discard any transient Health session. Manual retry
                // remains available.
                self.watch.sync(latest)
                self.watchReconnectState = .opened
            } else {
                self.watchReconnectState = .failed
            }
        }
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
