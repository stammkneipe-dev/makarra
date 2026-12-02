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
    private(set) var finishing = false
    /// Bumped when a rest runs out in the foreground; the view plays haptics on it.
    private(set) var restElapsedCount = 0
    private(set) var catalog: [Exercise] = []
    var finishError: APIError?
    /// A failed skip or delete on a plan card.
    private(set) var planError: APIError?

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let store: any DraftStore
    @ObservationIgnored private let notifier: any RestNotifier
    @ObservationIgnored private let now: @Sendable () -> Date
    @ObservationIgnored private let activity: any RestActivityController
    @ObservationIgnored private let defaultRest: @MainActor () -> Int
    @ObservationIgnored private let health: HealthSync
    @ObservationIgnored private var activitySync: Task<Void, Never>?

    init(
        app: LoginState,
        store: any DraftStore = FileDraftStore(),
        notifier: any RestNotifier = SystemRestNotifier(),
        activity: any RestActivityController = SystemRestActivity(),
        now: @escaping @Sendable () -> Date = { Date() },
        defaultRest: @escaping @MainActor () -> Int = { RestPreference.seconds() },
        health: HealthSync? = nil
    ) {
        self.app = app
        self.store = store
        self.notifier = notifier
        self.now = now
        self.activity = activity
        self.defaultRest = defaultRest
        self.health = health ?? HealthSync(app: app)
        draft = store.load()
        LiveTraining.model = self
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
        next.startedAt = now()
        update(next)
    }

    func startFree() {
        guard draft == nil, let today = CalendarDate.today(now: now()) else { return }
        var next = WorkoutDraft.free(performedOn: today, clientRequestID: Self.newRequestID())
        next.startedAt = now()
        update(next)
    }

    func addExercise(_ exercise: Exercise) {
        guard var current = draft else { return }
        let rest = defaultRest()
        let sets = (0..<3).map { _ in
            WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: nil, restSeconds: rest, done: false)
        }
        current.exercises.append(.init(id: UUID(), exerciseID: exercise.id, name: exercise.displayName, notes: nil, sets: sets))
        update(current)
    }

    /// Checking a set off starts its rest; unchecking leaves a running rest alone.
    func toggleSet(exerciseID: UUID, setID: UUID) async {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].done.toggle()
        let set = current.exercises[path.exercise].sets[path.set]
        if set.done {
            current.rest.start(seconds: set.restSeconds, now: now())
        }
        update(current)
        if set.done, let end = current.rest.endsAt {
            await notifier.schedule(at: end, title: "Pause vorbei", body: current.exercises[path.exercise].name)
        }
    }

    func setReps(_ reps: Int, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].reps = reps
        update(current)
    }

    func setWeight(_ weight: Double?, exerciseID: UUID, setID: UUID) {
        guard var current = draft, let path = indices(in: current, exerciseID: exerciseID, setID: setID) else { return }
        current.exercises[path.exercise].sets[path.set].weightKg = weight
        update(current)
    }

    func skipRest() async {
        guard var current = draft else { return }
        current.rest.skip()
        update(current)
        await notifier.cancel()
    }

    /// Called by the view when the rest it waited for ends. A newer rest is left running.
    func restElapsed(endingAt end: Date) {
        guard var current = draft, current.rest.endsAt == end else { return }
        current.rest.skip()
        update(current)
        restElapsedCount += 1
    }

    /// Posts the completed sets once, then marks the plan done. Either step can fail and be retried:
    /// the session post replays through `client_request_id`, the plan update is idempotent.
    func finish() async {
        guard let current = draft, !finishing, let body = current.newWorkout() else { return }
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
            let complete: Endpoint<Plan>
            do {
                complete = try .completePlan(id: planID, sessionID: workout.id)
            } catch {
                finishError = .invalidRequest(error.detail)
                return
            }
            do {
                _ = try await app.send(complete)
            } catch {
                finishError = error
                return
            }
        }
        update(nil)
        await notifier.cancel()
        let end = now()
        await health.exportStrength(start: current.startedAt ?? end, end: end)
        await load()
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
        update(nil)
        await notifier.cancel()
    }

    func loadCatalog() async {
        guard catalog.isEmpty else { return }
        guard let list = try? await app.send(.exercises) else { return }
        catalog = ExerciseCatalog.strength(list)
    }

    private func update(_ next: WorkoutDraft?) {
        draft = next
        store.save(next)
        // Chained so the activity sees the drafts in order even when updates come fast.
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
