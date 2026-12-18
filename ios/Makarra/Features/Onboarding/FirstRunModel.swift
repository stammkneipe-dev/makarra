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

    var answers = ProgramAnswers()
    var step = FirstRunStep.welcome
    private(set) var presented = false
    /// The live list from `GET /api/programs`; the plan step shows a placeholder while it loads.
    private(set) var programs: Loadable<[Program]> = .loading
    private(set) var health = HealthRequest.initial
    private(set) var userID: String?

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
    func requestHealth() async {
        health = .running
        var ok = await healthSync.connect(.workouts)
        if ok { ok = await healthSync.connect(.bodyMass) }
        health = ok ? .returned : .failed
    }

    /// Skipping or closing: marks it seen, changes nothing on the server.
    func close() {
        if let userID { seen.markSeen(userID: userID) }
        presented = false
    }

    /// "Fertig" or a plan: the weekly ring follows the chosen frequency from day one.
    func finish(opening programID: String?) async {
        if app.profile?.weeklyStrengthTarget != answers.frequency.weeklyTarget {
            try? await app.setWeeklyStrengthTarget(answers.frequency.weeklyTarget)
        }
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
