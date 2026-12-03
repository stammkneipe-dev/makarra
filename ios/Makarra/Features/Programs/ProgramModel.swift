import Foundation
import Observation

/// Trainingspläne in the Kraft tab: the list, the current run, starting, and ending. A failed
/// load leaves the section out; the rest of the tab stays usable.
@MainActor
@Observable
final class ProgramModel {
    /// What the start sheet's save led to.
    enum StartOutcome: Equatable {
        case started(ProgramRun)
        /// Another plan runs; the caller asks before it sends `replace: true`.
        case needsReplace
        case failed
    }

    private(set) var programs: Loadable<[Program]> = .loading
    private(set) var run: ProgramRun?
    /// Whether this account ever started a plan; nobody else sees the three questions first.
    private(set) var hasHistory = true
    private(set) var runLoaded = false
    private(set) var busy = false
    var error: APIError?

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let now: @Sendable () -> Date

    init(app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.app = app
        self.now = now
    }

    var builtin: [Program] { programs.value?.filter(\.builtin) ?? [] }
    var own: [Program] { programs.value?.filter { !$0.builtin } ?? [] }

    func program(id: String?) -> Program? {
        guard let id else { return nil }
        return programs.value?.first { $0.id == id }
    }

    var weeklyTarget: Int? {
        if case .signedIn(let profile) = app.state { profile.weeklyStrengthTarget } else { nil }
    }

    func load() async {
        programs = programs.reloading
        async let listResult = result(.programs)
        async let currentResult = result(.currentProgramRun)
        let (list, current) = await (listResult, currentResult)
        programs = programs.finished(list.map(\.programs))
        switch current {
        case .success(let value):
            run = value.run
            runLoaded = true
            if value.run == nil, case .success(let runs) = await result(.programRuns) {
                hasHistory = !runs.runs.isEmpty
            } else {
                hasHistory = true
            }
        case .failure:
            break
        }
    }

    func reloadRun() async {
        if case .success(let value) = await result(.currentProgramRun) {
            run = value.run
            runLoaded = true
        }
    }

    func start(_ draft: ProgramStartDraft, replace: Bool, routines: [Template], planning: PlanningModel) async -> StartOutcome {
        guard !busy, let body = draft.body(replace: replace) else { return .failed }
        busy = true
        defer { busy = false }
        do {
            let started = try await app.send(try encoded { () throws(UnencodableBody) in try .startProgramRun(body) })
            run = started
            hasHistory = true
            if draft.pausesRoutines {
                for overlap in draft.overlapping(routines) {
                    await planning.setPaused(overlap.routine, paused: true)
                }
            }
            if draft.setsWeeklyTarget { await setWeeklyTarget(draft.sessionsPerWeek) }
            return .started(started)
        } catch {
            if case .conflict = error, !replace { return .needsReplace }
            self.error = error
            return .failed
        }
    }

    /// The plan to start now: today's open plan of the run, else one the server creates for today.
    func planToday() async -> Plan? {
        guard let run, let today = CalendarDate.today(now: now()) else { return nil }
        do {
            return try await app.send(try encoded { () throws(UnencodableBody) in try .nextProgramPlan(runID: run.id, on: today) })
        } catch {
            self.error = error
            return nil
        }
    }

    func update(_ patch: ProgramRunPatch) async {
        guard let run else { return }
        do {
            let updated = try await app.send(try encoded { () throws(UnencodableBody) in try .updateProgramRun(id: run.id, patch) })
            switch patch {
            case .end, .dismiss: self.run = nil
            case .weekdays, .progressive: self.run = updated
            }
        } catch {
            self.error = error
        }
    }

    func create(_ body: NewProgramBody) async -> Program? {
        guard !busy else { return nil }
        busy = true
        defer { busy = false }
        do {
            let program = try await app.send(try encoded { () throws(UnencodableBody) in try .createProgram(body) })
            programs = programs.map { $0.filter { $0.id != program.id } + [program] }
            return program
        } catch {
            self.error = error
            return nil
        }
    }

    func delete(_ program: Program) async {
        do {
            _ = try await app.send(.deleteProgram(id: program.id))
            programs = programs.map { $0.filter { $0.id != program.id } }
        } catch {
            self.error = error
        }
    }

    /// The last weights of each main exercise, as start-weight hints. Missing history stays empty.
    func suggestions(for exerciseIDs: [String]) async -> [String: Double] {
        var found: [String: Double] = [:]
        for id in exerciseIDs {
            if case .success(let response) = await result(.progression(exerciseID: id)), let kg = response.suggestion.suggestedWeightKg {
                found[id] = kg
            }
        }
        return found
    }

    /// One program outside the loaded list, for example a deleted list entry's next plan.
    func fetch(id: String) async -> Loadable<Program> {
        Loadable.loading.finished(await result(.program(id: id)))
    }

    func clearError() {
        error = nil
    }

    private func setWeeklyTarget(_ target: Int) async {
        guard case .signedIn(let profile) = app.state else { return }
        let update = ProfileUpdate(displayName: profile.displayName, heightCm: profile.heightCm, weeklyStrengthTarget: target)
        do {
            _ = try await app.send(try encoded { () throws(UnencodableBody) in try .updateProfile(update) })
        } catch {
            self.error = error
        }
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}
