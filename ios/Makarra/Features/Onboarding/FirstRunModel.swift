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

    @ObservationIgnored let app: LoginState
    @ObservationIgnored let healthSync: HealthSync
    @ObservationIgnored private let seen: FirstRunSeenStore

    init(app: LoginState, healthSync: HealthSync, defaults: UserDefaults = .standard) {
        self.app = app
        self.healthSync = healthSync
        seen = FirstRunSeenStore(defaults: defaults)
    }

    /// Run once per sign-in. Reads who the account is and whether it trained yet.
    func evaluate() async {
        guard case .signedIn = app.state, !presented,
              case .success(let export) = await result(.export)
        else { return }
        userID = export.user.id
        guard !seen.isSeen(userID: export.user.id) else { return }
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
            seen.markSeen(userID: export.user.id)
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

    /// The one "Weiter" of the Health step: the iOS sheet for both scopes, through `HealthSync`.
    /// Both scopes must succeed together; a partial connection is rolled back (#36).
    func requestHealth() async {
        health = .running
        let prior = (healthSync.isConnected(.workouts), healthSync.isConnected(.bodyMass))
        healthBefore = prior
        var ok = await healthSync.connect(.workouts)
        if ok { ok = await healthSync.connect(.bodyMass) }
        if ok {
            healthBefore = nil
            health = .returned
        } else {
            rollbackHealth(from: prior)
            health = .failed
        }
    }

    /// Explicitly continues without Health, dropping anything this step enabled (#36).
    func declineHealth() {
        if let prior = healthBefore { rollbackHealth(from: prior) }
        healthBefore = nil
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
        close()
        if let programID { IntentRouter.shared.pending = .showProgram(id: programID) }
    }

    /// Explicitly continues without saving the weekly goal; the account still counts as seen.
    func skipFinish(opening programID: String?) {
        finishState = .ready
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
