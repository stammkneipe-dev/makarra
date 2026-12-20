import Foundation
import Observation

/// Templates, routines, and the planning sheet's saves. Every write is followed by a reload of the
/// templates, so the Routinen section shows what the server stored.
@MainActor
@Observable
final class PlanningModel {
    /// What a save produced. A plan for today offers "Jetzt starten".
    enum Saved: Equatable {
        case plan(Plan, isToday: Bool)
        case routine(Template)
    }

    private(set) var templates: [Template] = []
    private(set) var lastWorkout: StrengthWorkout?
    /// Built-in single workouts (ADR-037); empty when the Worker predates them.
    private(set) var readyWorkouts: [ReadyWorkout] = []
    private(set) var loaded = false
    private(set) var saving = false
    private(set) var error: APIError?

    @ObservationIgnored let app: LoginState
    @ObservationIgnored private let now: @Sendable () -> Date

    init(app: LoginState, now: @escaping @Sendable () -> Date = { Date() }) {
        self.app = app
        self.now = now
    }

    var routines: [Template] { templates.filter(\.isRoutine) }

    /// The suggested starters show only to someone who has no template yet.
    var showsStarters: Bool { loaded && templates.isEmpty }

    var today: CalendarDate? { CalendarDate.today(now: now()) }

    func load() async {
        do {
            templates = try await app.send(.templates).templates
            let latest = try await app.send(.sessions(limit: 1, type: .strength)).sessions.first
            if case .strength(let workout) = latest, !workout.exercises.isEmpty {
                lastWorkout = workout
            } else {
                lastWorkout = nil
            }
            loaded = true
        } catch {
            self.error = error
        }
        // Optional: a Worker without the route answers 404 and the section stays away.
        await app.gymStore.load(using: app)
        if let list = try? await app.send(.readyWorkouts(gymActive: app.gymStore.filtersExercises)) {
            readyWorkouts = list.readyWorkouts
        }
    }

    /// A ready workout as today's plan, through the server so the plan is an ordinary one.
    func plan(_ workout: ReadyWorkout, requestID: String = PlanDraft.newRequestID()) async -> Plan? {
        guard !saving, let today else { return nil }
        saving = true
        defer { saving = false }
        do {
            return try await app.send(try encoded { () throws(UnencodableBody) in
                try .planReadyWorkout(id: workout.id, on: today, requestID: requestID)
            })
        } catch {
            self.error = error
            return nil
        }
    }

    /// Sends the draft's request. A starter is saved as a template before its plan, so it shows up
    /// under Vorlagen next time. Both posts carry an idempotency key, so a retry is safe.
    func save(_ draft: PlanDraft) async -> Saved? {
        guard !saving, let today, let request = draft.request(today: today) else { return nil }
        saving = true
        defer { saving = false }
        do {
            let saved = try await send(request, today: today)
            await reloadTemplates()
            return saved
        } catch {
            self.error = error
            return nil
        }
    }

    func setPaused(_ template: Template, paused: Bool) async {
        do {
            _ = try await app.send(try encoded { () throws(UnencodableBody) in try .pauseTemplate(id: template.id, paused: paused) })
        } catch {
            self.error = error
        }
        await reloadTemplates()
    }

    func delete(_ template: Template) async {
        do {
            _ = try await app.send(.deleteTemplate(id: template.id))
        } catch {
            self.error = error
        }
        await reloadTemplates()
    }

    func clearError() {
        error = nil
    }

    private func send(_ request: PlanRequest, today: CalendarDate) async throws(APIError) -> Saved {
        switch request {
        case .plan(let body, let starter):
            if let starter {
                _ = try await app.send(try encoded { () throws(UnencodableBody) in try .createTemplate(starter) })
            }
            let plan = try await app.send(try encoded { () throws(UnencodableBody) in try .createPlan(body) })
            return .plan(plan, isToday: plan.plannedOn == today)
        case .createTemplate(let body):
            return .routine(try await app.send(try encoded { () throws(UnencodableBody) in try .createTemplate(body) }))
        case .updateTemplate(let id, let update):
            return .routine(try await app.send(try encoded { () throws(UnencodableBody) in try .updateTemplate(id: id, update) }))
        }
    }

    private func reloadTemplates() async {
        if let list = try? await app.send(.templates) { templates = list.templates }
    }
}

/// Builds an endpoint whose body may fail to encode, as an `APIError` the caller already handles.
@MainActor
func encoded<Response>(_ make: () throws(UnencodableBody) -> Endpoint<Response>) throws(APIError) -> Endpoint<Response> {
    do {
        return try make()
    } catch {
        throw .invalidRequest(error.detail)
    }
}

/// "Als Vorlage speichern" for one logged strength workout.
@MainActor
enum SessionTemplate {
    static func save(app: LoginState, sessionID: String, title: String) async throws(APIError) -> Template {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { throw .invalidRequest("empty title") }
        return try await app.send(try encoded { () throws(UnencodableBody) in try .templateFromSession(id: sessionID, title: trimmed) })
    }
}
