import Foundation
import Observation

/// The Einführung after sign-in: whether it shows, the answers, Health, and the weekly target.
@MainActor
@Observable
final class FirstRunModel {
    /// How the Health step stands. `returned` is after the iOS sheet closed, allowed or not;
    /// `failed` is HealthKit erroring or the request timing out (`TaskTimeout`).
    enum HealthRequest: Equatable {
        case initial, running, returned, failed
    }

    /// The final step's weekly target save; only a success (or an explicit skip) closes the intro.
    enum FinishState: Equatable {
        case ready, saving, failed(APIError)
    }

    var answers = ProgramAnswers()
    var step = FirstRunStep.welcome
    private(set) var presented = false
    /// The live list from `GET /api/programs`; the plan step shows a placeholder while it loads.
    private(set) var programs: Loadable<[Program]> = .loading
    private(set) var health = HealthRequest.initial
    private(set) var finishState = FinishState.ready
    private(set) var userID: String?
    @ObservationIgnored private var healthBefore: (workouts: Bool, bodyMass: Bool)?
    /// Bumped by every request, skip and give-up, so a late HealthKit answer is dropped.
    @ObservationIgnored private var healthAttempt = 0
    @ObservationIgnored private var graceTask: Task<Void, Never>?
    /// How long the Health step waits once the app is active again after the iOS sheet. The sheet
    /// itself keeps `SystemHealthStore.requestTimeout`; once it closed, a real answer comes within
    /// a second, so 30 s only covers a lost callback.
    @ObservationIgnored private let activeGrace: Duration

    @ObservationIgnored let app: LoginState
    @ObservationIgnored let healthSync: HealthSync
    @ObservationIgnored private let seen: FirstRunSeenStore
    @ObservationIgnored private let defaults: UserDefaults

    init(app: LoginState, healthSync: HealthSync, defaults: UserDefaults = .standard, activeGrace: Duration = .seconds(30)) {
        self.app = app
        self.activeGrace = activeGrace
        self.healthSync = healthSync
        seen = FirstRunSeenStore(defaults: defaults)
        self.defaults = defaults
    }

    /// Run once per sign-in. Reads who the account is and whether it trained yet.
    func evaluate() async {
        guard case .signedIn = app.state, !presented else { return }
        guard let userID = await app.resolveAccountIdentity() else { return }
        self.userID = userID
        guard !seen.isSeen(userID: userID) else { return }
        async let sessions = result(.sessions(limit: 1))
        async let current = result(.currentProgramRun)
        async let past = result(.programRuns)
        let (sessionList, currentRun, pastRuns) = await (sessions, current, past)
        let activity = AccountActivity(
            sessions: try? sessionList.get().sessions.count,
            currentRun: (try? currentRun.get()).map { $0.run != nil },
            pastRuns: try? pastRuns.get().runs.count
        )
        if FirstRunRule.shouldShow(seen: false, activity: activity) {
            await open()
        } else if activity == .active {
            // An account that already trained never needs it on this device.
            seen.markSeen(userID: userID)
        }
    }

    /// From Einstellungen, or after `evaluate` decided.
    func open() async {
        answers = ProgramAnswers()
        step = .welcome
        health = .initial
        presented = true
        programs = programs.reloading
        programs = programs.finished(await result(.programs).map(\.programs))
    }

    var suggestion: (best: Program, others: [Program])? {
        ProgramSuggestion.pick(answers, programs: programs.value ?? [])
    }

    /// The one "Weiter" of the Health step: one iOS sheet for both scopes, through `HealthSync`.
    /// Both scopes must succeed together; a partial connection is rolled back (#36). While it runs
    /// the step offers "Ohne Apple Health weiter"; an answer after a skip or give-up is dropped.
    func requestHealth() async {
        healthAttempt += 1
        let attempt = healthAttempt
        health = .running
        let prior = (healthSync.isConnected(.workouts), healthSync.isConnected(.bodyMass))
        healthBefore = prior
        let connected = await healthSync.connect(Set(HealthScope.allCases))
        guard attempt == healthAttempt else {
            // Skipped or given up meanwhile: whatever this late answer connected goes again.
            if health == .failed { rollbackHealth(from: prior) }
            return
        }
        settleHealth(connected: connected, prior: prior)
    }

    /// The app is active again, so the iOS sheet closed. Waits `activeGrace` for the answer, then
    /// takes what iOS reports as allowed or offers the retry.
    func appBecameActive() {
        guard health == .running else { return }
        let attempt = healthAttempt
        graceTask?.cancel()
        graceTask = Task { [activeGrace] in
            try? await Task.sleep(for: activeGrace)
            guard !Task.isCancelled, attempt == healthAttempt, health == .running, let prior = healthBefore else { return }
            healthAttempt += 1
            settleHealth(connected: healthSync.connectAllowed(Set(HealthScope.allCases)), prior: prior)
        }
    }

    private func settleHealth(connected: Set<HealthScope>, prior: (workouts: Bool, bodyMass: Bool)) {
        graceTask?.cancel()
        graceTask = nil
        if connected == Set(HealthScope.allCases) {
            healthBefore = nil
            health = .returned
        } else {
            rollbackHealth(from: prior)
            health = .failed
        }
    }

    /// Explicitly continues without Health, also while the request still runs, dropping anything
    /// this step enabled (#36).
    func declineHealth() {
        healthAttempt += 1
        graceTask?.cancel()
        graceTask = nil
        if let prior = healthBefore { rollbackHealth(from: prior) }
        healthBefore = nil
        if health == .running { health = .failed }
        if let next = step.next { step = next }
    }

    private func rollbackHealth(from prior: (workouts: Bool, bodyMass: Bool)) {
        if !prior.workouts, healthSync.isConnected(.workouts) { healthSync.disconnect(.workouts) }
        if !prior.bodyMass, healthSync.isConnected(.bodyMass) { healthSync.disconnect(.bodyMass) }
    }

    /// Skipping or closing: marks it seen, changes nothing on the server.
    func close() {
        if let userID { seen.markSeen(userID: userID) }
        presented = false
    }

    /// Retries the weekly goal save or, on success, finishes the Einführung (#37).
    func finish(opening programID: String?) async {
        guard finishState != .saving else { return }
        finishState = .saving
        if app.profile?.weeklyStrengthTarget != answers.frequency.weeklyTarget {
            do {
                try await app.setWeeklyStrengthTarget(answers.frequency.weeklyTarget)
            } catch {
                finishState = .failed(error)
                return
            }
        }
        finishState = .ready
        saveEquipment()
        close()
        if let programID { IntentRouter.shared.pending = .showProgram(id: programID) }
    }

    /// The equipment answer becomes "Meine Ausstattung" (ADR-037); Einstellungen can change it.
    private func saveEquipment() {
        EquipmentPreference.save(EquipmentChoice(answers.equipment), to: defaults)
    }

    /// The coach path's finish: the start card was confirmed and a program started. Sync the weekly
    /// goal to the started program's days per week, the way the self path does from the frequency
    /// answer. Best effort: the program already started, so a failed sync must not strand the intro.
    func finishCoach() async {
        guard finishState != .saving else { return }
        finishState = .saving
        let current: CurrentProgramRun? = try? await app.send(.currentProgramRun)
        if let target = current?.run?.sessionsPerWeek, app.profile?.weeklyStrengthTarget != target {
            try? await app.setWeeklyStrengthTarget(target)
        }
        finishState = .ready
        close()
    }

    /// Explicitly continues without saving the weekly goal; the account still counts as seen.
    func skipFinish(opening programID: String?) {
        finishState = .ready
        saveEquipment()
        close()
        if let programID { IntentRouter.shared.pending = .showProgram(id: programID) }
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}
