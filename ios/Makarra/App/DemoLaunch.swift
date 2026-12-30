#if DEBUG
import Foundation
import os
import Synchronization

/// A Debug-only launch without network or keychain, for the accessibility audit in MakarraUITests
/// (#204). `MAKARRA_DEMO` in the launch environment picks the state; canned answers shaped like
/// openapi.json stand in for the API, and nothing is written to the keychain, Health, or the draft file.
enum DemoLaunch: String {
    /// The login screen.
    case signedOut = "signed-out"
    /// Signed in, nothing planned today, no workout running.
    case empty
    /// Signed in, no strength plan today, one endurance unit today and tomorrow.
    case endurance
    /// A startable plan for today, with the same stats as `empty`.
    case planned
    /// Signed in with a workout running: one set done, the rest counting down.
    case live
    /// Signed in with two Trainingspläne to choose from, so a UI test can prove each row opens
    /// its own detail.
    case programs
    /// Signed in with the network gone: every request fails, and only the offline cache answers.
    /// A UI test fills that cache in an earlier launch with `MAKARRA_DEMO_CACHE` set.
    case offline
    /// A fresh account: no session, no plan run, so the Einführung opens after sign-in. Health
    /// answers "allowed" without a sheet, and the profile `PATCH` is a `404`.
    case onboarding
    /// Home programs and ready workouts (ADR-037) next to a gym plan; planning a ready workout
    /// answers with a plan for today.
    case home
    /// Plan editing: an active Trainingsplan, a routine and next week's units, with the
    /// plan-editing capability of makarra-plan-api.md.
    case planEdits = "plan-edits"
    /// The same data, but the series preview reports a target conflict.
    case planEditsConflict = "plan-edits-conflict"

    static var current: DemoLaunch? {
        if let demo = ProcessInfo.processInfo.environment["MAKARRA_DEMO"].flatMap(DemoLaunch.init(rawValue:)) {
            return demo
        }
        #if MAKARRA_DEVICE_TEST_HOST
        // The isolated device test host never takes the real sign-in or Health path.
        return .empty
        #else
        return nil
        #endif
    }

    /// `MAKARRA_DEMO_REST` shortens the running rest of `live` to that many seconds, so a UI test
    /// can watch it end; ten minutes otherwise, which outlasts any audit.
    static var restSeconds: Int {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_REST"].flatMap(Int.init) ?? 600
    }

    /// `MAKARRA_DEMO_EXERCISES` appends that many more exercises to `live`, so a UI test can scroll
    /// the workout far past the first screen (#274). Zero keeps the two-exercise fixture.
    /// `MAKARRA_DEMO_WATCH_MISSED=1` makes the live demo show the late-Watch warning with a
    /// phone recorder and an eligible watch stand-in. Render-only fixture: it proves the warning
    /// layout and action wiring, never WatchConnectivity or Health recording.
    static var watchMissed: Bool {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_WATCH_MISSED"] == "1"
    }

    /// `MAKARRA_DEMO_HEALTH_HANG=1` makes the onboarding Health request never answer, like a lost
    /// HealthKit callback, so a UI test can reach the waiting state and its skip button.
    static var healthHangs: Bool {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_HEALTH_HANG"] == "1"
    }

    /// The intro's coach is reported unavailable, so the plan choice falls back to self-planning.
    static var coachOff: Bool {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_COACH_OFF"] == "1"
    }

    static var extraExercises: Int {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_EXERCISES"].flatMap(Int.init) ?? 0
    }

    /// `MAKARRA_DEMO_DELAY_MS` holds every demo `GET` that long, so a skeleton test can see the
    /// cold load instead of an instant answer. Zero keeps the demo as fast as before.
    static var delayMilliseconds: Int {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_DELAY_MS"].flatMap(Int.init) ?? 0
    }

    @MainActor
    func login() -> LoginState {
        let vault = DemoVault(token: self == .signedOut ? nil : "ft_" + String(repeating: "A", count: 43))
        return LoginState(vault: vault, cache: OfflineCache(directory: Self.cacheDirectory)) { tokens in
            APIClient(transport: DemoTransport(demo: self), tokens: tokens)
        }
    }

    /// `MAKARRA_DEMO_CACHE` names a folder that survives a relaunch, so an offline test can read
    /// what an earlier online launch wrote. Without it the demo uses one fixed scratch folder.
    static var cacheDirectory: URL {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? FileManager.default.temporaryDirectory
        let name = ProcessInfo.processInfo.environment["MAKARRA_DEMO_CACHE"] ?? "default"
        return base.appending(path: "DemoOfflineCache", directoryHint: .isDirectory)
            .appending(path: name, directoryHint: .isDirectory)
    }

    @MainActor
    func training(app: LoginState) -> TrainingModel {
        let missedWatch = self == .live && Self.watchMissed
        let health: HealthSync?
        if missedWatch {
            let suite = "dev.stammkneipe.makarra.demo.watchReconnect"
            let defaults = UserDefaults(suiteName: suite) ?? .standard
            defaults.removePersistentDomain(forName: suite)
            let demoHealth = HealthSync(app: app, store: DemoHealthStore(), defaults: defaults)
            _ = demoHealth.connectAllowed([.workouts])
            health = demoHealth
        } else {
            health = nil
        }
        return TrainingModel(
            app: app,
            store: DemoDraftStore(
                self == .live
                    ? Self.liveDraft(
                        now: Date(), restSeconds: Self.restSeconds, extraExercises: Self.extraExercises,
                        recorder: missedWatch ? .phone : .off
                    )
                    : nil
            ),
            notifier: SilentNotifier(),
            activity: SilentActivity(),
            health: health,
            session: NoWorkoutSession(),
            feedback: LoggedFeedback(),
            watch: NoWatch(),
            watchStarter: missedWatch ? DemoWatchStarter() : NoWatch()
        )
    }

    /// The Einführung with its own scratch defaults and a Health store that never prompts.
    @MainActor
    func firstRun(app: LoginState) -> FirstRunModel {
        let suite = "dev.stammkneipe.makarra.demo.firstRun"
        UserDefaults().removePersistentDomain(forName: suite)
        let defaults = UserDefaults(suiteName: suite) ?? .standard
        return FirstRunModel(app: app, healthSync: HealthSync(app: app, store: DemoHealthStore(hangs: Self.healthHangs), defaults: defaults), defaults: defaults)
    }

    /// Bankdrücken with its first set done and its rest running, then Rudern untouched, then
    /// `extraExercises` more Rudern-style exercises for a list that scrolls.
    static func liveDraft(now: Date, restSeconds: Int = 600, extraExercises: Int = 0, recorder: HealthRecorder = .off) -> WorkoutDraft? {
        guard let today = CalendarDate.today(now: now) else { return nil }
        let bench = WorkoutDraft.DraftExercise(id: UUID(), exerciseID: "barbell-bench-press-medium-grip", name: "Bankdrücken", notes: nil, sets: [
            .init(id: UUID(), reps: 8, weightKg: 60, restSeconds: 120, done: true),
            .init(id: UUID(), reps: 8, weightKg: 60, restSeconds: 120, done: false),
            .init(id: UUID(), reps: 8, weightKg: 60, restSeconds: 120, done: false),
        ], equipmentRaw: "barbell")
        let row = WorkoutDraft.DraftExercise(id: UUID(), exerciseID: "bent-over-barbell-row", name: "Rudern vorgebeugt", notes: nil, sets: [
            .init(id: UUID(), reps: 10, weightKg: 50, restSeconds: 90, done: false),
            .init(id: UUID(), reps: 10, weightKg: nil, restSeconds: 90, done: false),
        ])
        let extra = (0..<extraExercises).map { index in
            WorkoutDraft.DraftExercise(id: UUID(), exerciseID: "bent-over-barbell-row", name: "Übung \(index + 3)", notes: nil, sets: [
                .init(id: UUID(), reps: 10, weightKg: Double(40 + index), restSeconds: 90, done: false),
                .init(id: UUID(), reps: 10, weightKg: Double(40 + index), restSeconds: 90, done: false),
            ])
        }
        var draft = WorkoutDraft(clientRequestID: "demo-live", planID: nil, title: "Oberkörper A", performedOn: today, exercises: [bench, row] + extra)
        draft.startedAt = now.addingTimeInterval(-300)
        draft.recorder = recorder
        draft.rest.start(seconds: restSeconds, now: now)
        return draft
    }
}

private final class DemoVault: TokenVault {
    private let stored: Mutex<String?>

    init(token: String?) {
        stored = Mutex(token)
    }

    func token() throws(TokenStoreError) -> String? { stored.withLock { $0 } }
    func save(_ token: String) throws(TokenStoreError) { stored.withLock { $0 = token } }
    func delete() throws(TokenStoreError) { stored.withLock { $0 = nil } }
}

private final class DemoDraftStore: DraftStore {
    private let draft: Mutex<WorkoutDraft?>

    init(_ draft: WorkoutDraft?) {
        self.draft = Mutex(draft)
    }

    func load() -> WorkoutDraft? { draft.withLock { $0 } }
    func save(_ next: WorkoutDraft?) throws(DraftSaveError) { draft.withLock { $0 = next } }
}

private struct DemoHealthStore: HealthStore {
    var hangs = false
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool {
        guard hangs else { return true }
        try? await Task.sleep(for: .seconds(3600))
        return false
    }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { hangs ? .notAsked : .allowed }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}
}

private struct SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

private struct SilentActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

/// Plays nothing and logs what a phone would play, so a test run shows the rest-end cue fired:
/// `log show --predicate 'subsystem == "dev.stammkneipe.makarra" AND category == "demo"'`.
private struct LoggedFeedback: RestFeedback {
    private static let log = Logger(subsystem: "dev.stammkneipe.makarra", category: "demo")

    func play(_ cues: RestCues) async {
        Self.log.notice("rest cue gong=\(cues.gong, privacy: .public) haptic=\(cues.haptic, privacy: .public)")
    }
}

private struct NoWorkoutSession: WorkoutSessionController {
    func start(at date: Date) async -> Bool { false }
    func finish(at date: Date, syncIdentifier: String) async -> Bool { false }
    func discard() async {}
    func recover() async -> Bool { false }
}

private struct NoWatch: WatchMirror, WatchWorkoutStarter {
    var isAvailable: Bool { false }
    func sync(_ draft: WorkoutDraft?) {}
    func end(_ ending: WatchEnding) {}
    func start() async -> Bool { false }
}

/// Debug render fixture for the late-Watch warning screenshot. It never touches HealthKit or
/// WatchConnectivity; unit tests prove the real retry and recording rules.
private struct DemoWatchStarter: WatchWorkoutStarter {
    var succeeds = ProcessInfo.processInfo.environment["MAKARRA_DEMO_WATCH_FAIL"] != "1"
    var isAvailable: Bool { true }
    func start() async -> Bool { false }
    func start(workout: String) async -> Bool { false }
    func acknowledge(workout: String) {}
    func reconnect(workout: String) async -> Bool { succeeds }
}

/// In-memory studios for the demo, so the equipment screen can save without a Worker.
private final class DemoGyms: Sendable {
    static let shared = DemoGyms()

    private struct Range: Sendable {
        var min: Double
        var max: Double
        var step: Double
    }

    private struct Weight: Sendable {
        var equipment: String
        var exerciseId: String?
        var ranges: [Range]
    }

    private struct Record: Sendable {
        var id: String
        var name: String
        var detail: [String]
        var weights: [Weight]
        var allow: [String]
        var deny: [String]
        var active: Bool
    }

    private let records = Mutex<[Record]>([])

    /// `MAKARRA_DEMO_GYMS=two` seeds two locations with different equipment for #363 tests.
    static var seedTwo: Bool { ProcessInfo.processInfo.environment["MAKARRA_DEMO_GYMS"] == "two" }

    /// `MAKARRA_DEMO_GYM_FAIL=1` makes switching active gyms fail, so the previous one stays visible.
    static var failSwitch: Bool { ProcessInfo.processInfo.environment["MAKARRA_DEMO_GYM_FAIL"] == "1" }

    /// `MAKARRA_DEMO_OLD_CATALOG=1` omits `equipment_free`, like an old Worker or cached answer.
    static var oldCatalog: Bool { ProcessInfo.processInfo.environment["MAKARRA_DEMO_OLD_CATALOG"] == "1" }

    struct ActiveFilter: Sendable {
        let name: String
        let hasEquipment: Bool
        let coarse: [String]
        let allow: [String]
        let deny: [String]
    }

    func activeFilter() -> ActiveFilter? {
        seedIfNeeded()
        return records.withLock { current in
            guard let active = current.first(where: \.active) else { return nil }
            return ActiveFilter(
                name: active.name,
                hasEquipment: !active.detail.isEmpty,
                coarse: coarse(active.detail),
                allow: active.allow,
                deny: active.deny
            )
        }
    }

    private func seedIfNeeded() {
        guard Self.seedTwo else { return }
        records.withLock { current in
            guard current.isEmpty else { return }
            current = [
                Record(id: "g-nord", name: "Studio Nord", detail: ["barbell"], weights: [], allow: [], deny: [], active: true),
                Record(id: "g-keller", name: "Keller", detail: ["dumbbells"], weights: [], allow: [], deny: [], active: false),
            ]
        }
    }

    func answer(_ request: URLRequest) -> (status: Int, body: String)? {
        let url = request.url ?? URL(fileURLWithPath: "/")
        let segments = url.path().split(separator: "/").map(String.init)
        guard segments.first == "api", segments.dropFirst().first == "gyms" else { return nil }
        seedIfNeeded()
        let method = request.httpMethod ?? "GET"
        let payload = jsonObject(request.httpBody)
        if method == "POST" || method == "PATCH", let name = payload["name"] as? String {
            let editing = method == "PATCH" ? segments.last : nil
            if records.withLock({ $0.contains { $0.id != editing && $0.name == name } }) {
                return (409, #"{"error":{"code":"conflict","message":"Name taken.","details":{"reason":"name_taken"}}}"#)
            }
        }
        switch method {
        case "GET" where segments == ["api", "gyms"]:
            return (200, listBody())
        case "POST" where segments == ["api", "gyms"]:
            return create(payload)
        case "PATCH" where segments.count == 3:
            return patch(segments[2], payload)
        case "PUT" where segments.count == 4 && segments[3] == "active":
            if Self.failSwitch { return (500, #"{"error":{"code":"internal","message":"Studio konnte nicht gewechselt werden."}}"#) }
            return activate(segments[2])
        case "DELETE" where segments == ["api", "gyms", "active"]:
            records.withLock { current in for index in current.indices { current[index].active = false } }
            return (204, "")
        case "DELETE" where segments.count == 3:
            return delete(segments[2])
        default:
            return (404, DemoAPI.notFound)
        }
    }

    private func create(_ payload: [String: Any]) -> (status: Int, body: String) {
        let name = (payload["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !name.isEmpty else { return (400, DemoAPI.notFound) }
        let record = records.withLock { current -> Record in
            let created = Record(
                id: "g-demo-\(current.count + 1)",
                name: name,
                detail: strings(payload["equipment_detail"]),
                weights: weights(payload["weights"]),
                allow: strings(payload["exercise_allow"]),
                deny: strings(payload["exercise_deny"]),
                active: current.allSatisfy { !$0.active }
            )
            var next = current
            next.append(created)
            current = next
            return created
        }
        return (200, gymBody(record))
    }

    private func patch(_ id: String, _ payload: [String: Any]) -> (status: Int, body: String) {
        let updated = records.withLock { current -> Record? in
            guard let index = current.firstIndex(where: { $0.id == id }) else { return nil }
            if let name = payload["name"] as? String { current[index].name = name }
            if payload["equipment_detail"] != nil { current[index].detail = strings(payload["equipment_detail"]) }
            if payload["weights"] != nil { current[index].weights = weights(payload["weights"]) }
            if payload["exercise_allow"] != nil { current[index].allow = strings(payload["exercise_allow"]) }
            if payload["exercise_deny"] != nil { current[index].deny = strings(payload["exercise_deny"]) }
            return current[index]
        }
        guard let updated else { return (404, DemoAPI.notFound) }
        return (200, gymBody(updated))
    }

    private func activate(_ id: String) -> (status: Int, body: String) {
        let updated = records.withLock { current -> Record? in
            guard current.contains(where: { $0.id == id }) else { return nil }
            for index in current.indices { current[index].active = current[index].id == id }
            return current.first { $0.id == id }
        }
        guard let updated else { return (404, DemoAPI.notFound) }
        return (200, gymBody(updated))
    }

    private func delete(_ id: String) -> (status: Int, body: String) {
        let removed = records.withLock { current -> Bool in
            let before = current.count
            current = current.filter { $0.id != id }
            return current.count != before
        }
        guard removed else { return (404, DemoAPI.notFound) }
        return (200, #"{"deleted":true,"id":"\#(id)"}"#)
    }

    private func listBody() -> String {
        let gyms = records.withLock { $0 }.map(json)
        return encode(["gyms": gyms]) ?? #"{"gyms":[]}"#
    }

    private func gymBody(_ record: Record) -> String {
        encode(json(record)) ?? DemoAPI.notFound
    }

    private func json(_ record: Record) -> [String: Any] {
        [
            "id": record.id,
            "name": record.name,
            "equipment": coarse(record.detail),
            "equipment_detail": record.detail,
            "weights": record.weights.map { weight -> [String: Any] in
                var object: [String: Any] = [
                    "equipment": weight.equipment,
                    "ranges": weight.ranges.map { ["min_kg": $0.min, "max_kg": $0.max, "step_kg": $0.step] },
                ]
                object["exercise_id"] = weight.exerciseId ?? NSNull()
                return object
            },
            "exercise_allow": record.allow,
            "exercise_deny": record.deny,
            "active": record.active,
            "created_at": "2026-01-01T00:00:00.000Z",
        ]
    }

    private func coarse(_ detail: [String]) -> [String] {
        var values: [String] = []
        func add(_ value: String) {
            if !values.contains(value) { values.append(value) }
        }
        for id in detail {
            switch id {
            case "dumbbells": add("dumbbell")
            case "kettlebells": add("kettlebell")
            case "barbell", "ez_bar", "trap_bar": add("barbell")
            case "bands": add("band")
            case "lat_pulldown", "cable", "cable_crossover", "cable_row": add("cable")
            case "butterfly", "reverse_butterfly", "leg_extension", "leg_curl", "leg_press", "chest_press", "smith_machine", "other_machines": add("machine")
            case "pull_up_bar", "dip_bars", "captains_chair", "roman_chair", "exercise_ball", "bosu_ball", "ab_wheel", "sled", "battle_ropes", "suspension_trainer": add("other")
            default: break
            }
        }
        return values
    }

    private func strings(_ value: Any?) -> [String] {
        (value as? [Any])?.compactMap { $0 as? String } ?? []
    }

    private func weights(_ value: Any?) -> [Weight] {
        guard let rows = value as? [[String: Any]] else { return [] }
        return rows.compactMap { row in
            guard let equipment = row["equipment"] as? String else { return nil }
            let ranges = (row["ranges"] as? [[String: Any]])?.compactMap { range -> Range? in
                guard let min = number(range["min_kg"]), let max = number(range["max_kg"]), let step = number(range["step_kg"]) else { return nil }
                return Range(min: min, max: max, step: step)
            } ?? []
            return Weight(equipment: equipment, exerciseId: row["exercise_id"] as? String, ranges: ranges)
        }
    }

    private func number(_ value: Any?) -> Double? {
        if let value = value as? Double { return value }
        if let value = value as? Int { return Double(value) }
        if let value = value as? NSNumber { return value.doubleValue }
        return nil
    }

    private func jsonObject(_ data: Data?) -> [String: Any] {
        guard let data, let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
        return object
    }

    private func encode(_ object: Any) -> String? {
        guard JSONSerialization.isValidJSONObject(object),
              let data = try? JSONSerialization.data(withJSONObject: object),
              let text = String(data: data, encoding: .utf8) else { return nil }
        return text
    }
}

/// The intro's full coach path (consent → kickoff opener → answer → start card), enabled with
/// `MAKARRA_DEMO_COACH_ONBOARDING=1`. Unlike `CoachDemoScene` it keeps mutable state across requests,
/// so the device test can consent, read the model's opener, answer, and start a program.
private final class DemoCoach: Sendable {
    static let shared = DemoCoach()

    private struct State: Sendable {
        var consented = false
        var started = false
    }

    private let state = Mutex<State>(State())

    static var enabled: Bool {
        ProcessInfo.processInfo.environment["MAKARRA_DEMO_COACH_ONBOARDING"] == "1"
    }

    func answer(_ request: URLRequest) -> (status: Int, body: String)? {
        guard Self.enabled, let url = request.url else { return nil }
        let method = request.httpMethod ?? "GET"
        let path = url.path()

        if method == "GET", path == "/api/coach/status" {
            let consent = state.withLock { $0.consented } ? "true" : "false"
            return (200, #"{"available":true,"consent":\#(consent),"provider":{"id":"demo","name":"Demo","region":"US","privacy":"https://example.org","zdr":true}}"#)
        }
        if method == "GET", path == "/api/coach/history" {
            return (200, #"{"turns":[]}"#)
        }
        if method == "PUT", path == "/api/coach/consent" {
            state.withLock { $0.consented = true }
            return (200, #"{"ok":true}"#)
        }
        if method == "POST", path == "/api/coach/messages" {
            let body = (try? JSONSerialization.jsonObject(with: request.httpBody ?? Data())) as? [String: Any]
            if body?["kickoff"] as? String == "onboarding" {
                return (200, #"{"text":"Wie oft willst du pro Woche trainieren, was ist dein Ziel und wo trainierst du?","card":null}"#)
            }
            return (200, #"{"text":"Passend dazu schlage ich Ganzkörper Einsteiger vor.","card":{"kind":"start","summary":"Ganzkörper Einsteiger · 2× pro Woche","destructive":false,"token":"coach-start"}}"#)
        }
        if method == "POST", path == "/api/coach/confirm" || path == "/api/coach/dismiss" {
            state.withLock { $0.started = true }
            return (200, #"{"ok":true}"#)
        }
        if method == "GET", path == "/api/program-runs/current" {
            let started = state.withLock { $0.started }
            if started {
                return (200, #"{"run":{"id":"r-coach","client_request_id":null,"program_id":"ganzkoerper-einsteiger-2","title":"Ganzkörper Einsteiger","status":"active","weekdays":[1,4],"progressive":true,"sessions_per_week":2,"weeks":8,"deload_week":8,"sessions_done":0,"sessions_total":16,"started_on":"2026-12-08","finished_on":null,"next":null,"workouts":[],"exercises":[],"summary":null,"created_at":"2026-12-08T00:00:00.000Z","updated_at":"2026-12-08T00:00:00.000Z"}}"#)
            }
            return (200, #"{"run":null}"#)
        }
        return nil
    }
}

/// Read routes answer with fixed bodies; anything else is a `404`, which the screens show as they
/// would for a Worker without that route.
private struct DemoTransport: HTTPTransport {
    let demo: DemoLaunch

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        if demo == .offline { throw URLError(.notConnectedToInternet) }
        let url = request.url ?? URL(fileURLWithPath: "/")
        // The Strava preview and send are writes; the demo answers them with fixed, private data.
        if request.httpMethod == "POST", url.path == "/api/strava/preview" {
            let sent = (try? JSONSerialization.jsonObject(with: request.httpBody ?? Data())) as? [String: Any]
            let elapsed = sent?["elapsed_s"] as? Int
            let start = sent?["start"] as? [String: Any]
            let local = start?["local"] as? String
            let offset = start?["utc_offset_s"] as? Int
            guard let elapsed, let local, let offset else {
                return demoAnswer(url, #"{"preview":{"status":"incomplete","missing":["start","elapsed_s"]}}"#)
            }
            return demoAnswer(url, #"{"preview":{"status":"ready","summary":{"sport":"WeightTraining","title":"Krafttraining","start":{"local":"\#(local)","utc_offset_s":\#(offset),"utc":"\#(local):00Z"},"elapsed_s":\#(elapsed),"distance_m":null}}}"#)
        }
        if request.httpMethod == "POST", url.path == "/api/strava/exports" {
            return demoAnswer(url, #"{"export":{"id":"strava-1","session_id":"s-1","sport_type":"WeightTraining","visibility":"only_me","status":"sent","strava_activity_id":"21234316","created_at":"2026-12-14T18:00:00.000Z","updated_at":"2026-12-14T18:00:01.000Z"}}"#)
        }
        // The restore stays fast so the tabs appear at once; the screens' own reads are held.
        let restorePath = url.path() == "/api/profile" || url.path() == "/api/export"
        if request.httpMethod == "GET", !restorePath, DemoLaunch.delayMilliseconds > 0 {
            try? await Task.sleep(for: .milliseconds(DemoLaunch.delayMilliseconds))
        }
        if let reply = CoachDemoScene.current?.response(to: request) { return reply }
        if let reply = DemoPlanEdits.shared.answer(request, demo: demo) {
            let response = HTTPURLResponse(url: url, statusCode: reply.status, httpVersion: nil, headerFields: nil)
            return (Data(reply.body.utf8), response ?? URLResponse())
        }
        if let gym = DemoGyms.shared.answer(request) {
            let response = HTTPURLResponse(url: url, statusCode: gym.status, httpVersion: nil, headerFields: nil)
            return (Data(gym.body.utf8), response ?? URLResponse())
        }
        if let coach = DemoCoach.shared.answer(request) {
            let response = HTTPURLResponse(url: url, statusCode: coach.status, httpVersion: nil, headerFields: nil)
            return (Data(coach.body.utf8), response ?? URLResponse())
        }
        let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let type = queryItems.first { $0.name == "type" }?.value
        let gymActive = queryItems.contains { $0.name == "gym" && $0.value == "active" }
        // The intro saves its weekly goal; the demo answers it like the profile read, so the
        // happy path reaches the plan while a real failed PATCH keeps the intro open (#37).
        let writesProfile = request.httpMethod == "PATCH" && url.path == "/api/profile"
        let plansReady = request.httpMethod == "POST" && url.path.hasPrefix("/api/ready-workouts/") && url.path.hasSuffix("/plan")
        let api = DemoAPI(now: Date(), demo: demo)
        let body = plansReady ? api.readyPlan : request.httpMethod == "GET" || writesProfile ? api.body(path: url.path(), type: type, gymActive: gymActive) : nil
        let response = HTTPURLResponse(url: url, statusCode: body == nil ? 404 : 200, httpVersion: nil, headerFields: nil)
        return (Data((body ?? DemoAPI.notFound).utf8), response ?? URLResponse())
    }

    private func demoAnswer(_ url: URL, _ body: String, status: Int = 200) -> (Data, URLResponse) {
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

/// Every entry is from yesterday, so dates read "Gestern" on any day the audit runs.
private struct DemoAPI {
    static let notFound = #"{"error":{"code":"not_found","message":"Not in the demo."}}"#

    let now: Date
    let demo: DemoLaunch

    private func day(_ offset: Int) -> String {
        CalendarDate.today(now: now)?.adding(days: offset)?.description ?? "2026-12-01"
    }

    /// Eight real weeks ending in the current one, plus two trained days, so the ring, the week
    /// row and the heatmap show their normal shape in the demo.
    private func weekStats() -> String {
        guard let today = CalendarDate.today(now: now) else {
            return #"{"target":3,"weeks":[]}"#
        }
        let monday = today.isoWeekStart
        let weeks = (0..<8).reversed().compactMap { back -> String? in
            guard let start = monday.adding(days: -7 * back), let end = start.adding(days: 6) else { return nil }
            let strength = back == 0 ? 1 : (back.isMultiple(of: 2) ? 2 : 3)
            let bike = back.isMultiple(of: 2) ? 0 : 1
            return #"{"week_start":"\#(start)","week_end":"\#(end)","strength_sessions":\#(strength),"bike_sessions":\#(bike),"swim_sessions":0,"swim_minutes":0,"swim_distance_m":0,"met_target":\#(strength >= 3)}"#
        }
        let days = [-2, -4].compactMap { today.adding(days: $0) }.map { date in
            #"{"performed_on":"\#(date)","sessions":1,"strength_sessions":1,"bike_sessions":0,"swim_sessions":0,"minutes":45,"distance_m":0,"level":1}"#
        }
        return #"{"target":3,"weeks":[\#(weeks.joined(separator: ","))],"days":[\#(days.joined(separator: ","))]}"#
    }

    /// Two endurance drafts, today and tomorrow, with the T1 totals a real Worker computes.
    private var endurancePlans: String {
        #"{"endurance_plans":[{"id":"e-run","planned_on":"\#(day(0))","title":"6×400 m mit Trabpause","notes":null,"discipline":"run","recipe_version":1,"recipe":{"version":1,"discipline":"run","blocks":[{"repeat":6,"steps":[{"role":"work","distance_m":400,"target":{"kind":"pace_km","seconds":270}},{"role":"recovery","distance_m":200,"target":{"kind":"pace_km","seconds":390}}]}]},"revision":1,"created_at":"\#(day(-1))T10:00:00.000Z","updated_at":"\#(day(-1))T10:00:00.000Z","summary":{"warmup_s":0,"work_s":648,"recovery_s":468,"cooldown_s":0,"total_s":1116,"work_m":2400,"total_m":3600}},{"id":"e-bike","planned_on":"\#(day(1))","title":"3×10 min bei 90 % FTP","notes":null,"discipline":"bike","recipe_version":1,"recipe":{"version":1,"discipline":"bike","blocks":[{"repeat":3,"steps":[{"role":"work","duration_s":600,"target":{"kind":"ftp_pct","value":90}},{"role":"recovery","duration_s":300,"recovery_kind":"active","target":{"kind":"ftp_pct","value":50}}]}]},"revision":1,"created_at":"\#(day(-1))T10:00:00.000Z","updated_at":"\#(day(-1))T10:00:00.000Z","summary":{"warmup_s":0,"work_s":1800,"recovery_s":900,"cooldown_s":0,"total_s":2700,"work_m":null,"total_m":null}}]}"#
    }

    func body(path: String, type: String?, gymActive: Bool = false) -> String? {
        let segments = path.split(separator: "/").map(String.init)
        if let body = DemoPlanEdits.shared.body(path: path, demo: demo) { return body }
        switch segments {
        case ["api", "coach", "status"] where demo == .onboarding && DemoLaunch.coachOff:
            return #"{"available":false,"consent":false,"provider":null}"#
        case ["api", "coach", "status"] where demo == .onboarding:
            return #"{"available":true,"consent":false,"provider":{"id":"demo","name":"Demo","region":"US","privacy":"https://example.org","zdr":true}}"#
        case ["api", "coach", "status"]:
            return #"{"available":true,"consent":true,"provider":{"id":"demo","name":"Demo","region":"US","privacy":"https://example.org","zdr":true}}"#
        case ["api", "coach", "history"]:
            return #"{"turns":[{"message":"Wann ist mein nächstes Training?","reply":"Heute steht Oberkörper A an. Ich halte die Einheit kurz."}]}"#
        case ["api", "profile"]:
            return #"{"display_name":"Demo","height_cm":183,"weekly_strength_target":3,"latest_bodyweight":{"measured_on":"\#(day(-1))","weight_kg":84.2}}"#
        case ["api", "export"]:
            return #"{"user":{"id":"u-demo","email":"demo@example.com","created_at":"2026-01-01T00:00:00.000Z"}}"#
        case ["api", "tokens"]:
            return #"{"tokens":[{"id":"t-1","name":"iPhone","created_at":"2026-11-30T20:00:00.000Z","last_used_at":"2026-12-08T07:00:00.000Z","revoked_at":null}]}"#
        case ["api", "plans"]: return #"{"plans":[\#(plan)]}"#
        case ["api", "endurance-plans"]:
            switch demo {
            case .empty, .home, .onboarding:
                // These fixtures promise an empty today or a fresh account; endurance cards belong
                // to the live/planned/endurance demo screens.
                return #"{"endurance_plans":[]}"#
            default:
                return endurancePlans
            }
        case ["api", "templates"]: return #"{"templates":[]}"#
        case ["api", "programs"]:
            switch demo {
            case .programs:
                return #"{"programs":[\#(program(id: "program-ganzkoerper", title: "Ganzkörper", workout: "Ganzkörper A")),\#(program(id: "program-oberkoerper", title: "Oberkörper", workout: "Oberkörper B"))]}"#
            case .home:
                return #"{"programs":[\#(program(id: ProgramSuggestion.fullBody2, title: "Ganzkörper Einsteiger", workout: "Ganzkörper A", perWeek: 2)),\#(program(id: ProgramSuggestion.dumbbells2, title: "Kurzhantel Ganzkörper", workout: "Kurzhantel A", perWeek: 2, equipment: "dumbbells", requires: #"["dumbbell","kettlebell"]"#)),\#(program(id: ProgramSuggestion.home2, title: "Zuhause Ganzkörper 2×", workout: "Zuhause A", perWeek: 2, equipment: "home", requires: "[]")),\#(program(id: "zuhause-band-2", title: "Zuhause mit Band 2×", workout: "Band A", perWeek: 2, equipment: "home", requires: #"["band"]"#))]}"#
            case .onboarding:
                return #"{"programs":[\#(program(id: ProgramSuggestion.home2, title: "Zuhause Ganzkörper 2×", workout: "Zuhause A", perWeek: 2, equipment: "home", requires: "[]")),\#(program(id: ProgramSuggestion.fullBody2, title: "Ganzkörper Einsteiger", workout: "Ganzkörper A", perWeek: 2, about: "Zwei Ganzkörper-Einheiten pro Woche für den Einstieg.")),\#(program(id: ProgramSuggestion.dumbbells2, title: "Kurzhantel Ganzkörper", workout: "Kurzhantel A", perWeek: 2, about: "Zwei Einheiten pro Woche nur mit Kurzhanteln."))]}"#
            default:
                return #"{"programs":[]}"#
            }
        case ["api", "ready-workouts"] where demo == .home: return readyWorkouts
        case ["api", "program-runs", "current"]: return #"{"run":null}"#
        case ["api", "program-runs"]: return #"{"runs":[]}"#
        case ["api", "entitlement"]: return #"{"tier":"none"}"#
        case ["api", "strava", "connection"]:
            return #"{"enabled":true,"connected":true,"connected_at":"\#(day(-1))T18:00:00.000Z","scope":"activity:write"}"#
        case ["api", "stats", "progression"]: return #"{"exercises":[]}"#
        case ["api", "stats", "muscles"]: return #"{"weeks":[],"summary":[]}"#
        case ["api", "stats", "weeks"]:
            return weekStats()
        case ["api", "bodyweight"]:
            return #"{"entries":[{"id":"bw-1","measured_on":"\#(day(-1))","weight_kg":84.2,"notes":null,"created_at":"\#(day(-1))T06:30:00.000Z"}]}"#
        case ["api", "bodyweight", "trend"]:
            return #"{"from":"\#(day(-182))","to":"\#(day(0))","points":[{"id":"bw-1","measured_on":"\#(day(-1))","weight_kg":84.2,"notes":null}],"latest":{"id":"bw-1","measured_on":"\#(day(-1))","weight_kg":84.2,"notes":null},"delta_kg":null,"window_delta_kg":0,"slope_kg_per_week":null}"#
        case ["api", "exercises"]: return exercisesBody(gymActive: gymActive)
        case ["api", "session-proposal"]:
            return #"{"proposal":[{"exercise":\#(bench),"matched_muscles":["chest"],"last_used_on":"\#(day(-1))"},{"exercise":\#(incline),"matched_muscles":["chest","shoulders"],"last_used_on":null},{"exercise":\#(row),"matched_muscles":["back"],"last_used_on":null}]}"#
        case _ where segments.count == 4 && segments[0...1] == ["api", "exercises"] && segments[3] == "similar":
            return #"{"suggestions":[\#(inclineWithRank)]}"#
        case _ where segments.count == 4 && segments[0...1] == ["api", "exercises"] && segments[3] == "settings":
            return #"{"exercise_id":"\#(segments[2])","settings":[]}"#
        case _ where segments.count == 4 && segments[0...1] == ["api", "exercises"] && segments[3] == "progression":
            return #"{"exercise_id":"\#(segments[2])","suggestion":{"kind":"no_history","sets":3,"reps":8}}"#
        case ["api", "sessions"] where demo == .onboarding: return #"{"sessions":[]}"#
        case ["api", "sessions"]:
            let all = [("strength", strength(day(-1))), ("bike", bike(day(-1))), ("swim", swim(day(-1)))]
            return #"{"sessions":["# + all.filter { type == nil || $0.0 == type }.map(\.1).joined(separator: ",") + "]}"
        default:
            return nil
        }
    }

    /// One Trainingsplan with a single workout, titled by the caller so a test can tell two apart.
    private func program(
        id: String, title: String, workout: String, perWeek: Int = 3, about: String = "Drei Einheiten die Woche.",
        equipment: String = "gym", requires: String = #"["barbell","cable"]"#
    ) -> String { #"""
    {"id":"\#(id)","builtin":true,"client_request_id":null,"title":"\#(title)","description":"\#(about)","display_title":"\#(title)","display_description":"\#(about)",
     "experience":"beginner","equipment":"\#(equipment)","sessions_per_week":\#(perWeek),"weeks":8,"deload_week":null,"deload_load_percent":70,"next_program_id":null,
     "categories":["\#(equipment)"],"requires":\#(requires),
     "workouts":[{"id":"\#(id)-w1","position":1,"title":"\#(workout)","display_title":"\#(workout)","estimated_minutes":30,"exercises":[
       {"id":"\#(id)-e1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","exercise_display_name":"Bankdrücken","position":1,
        "sets":3,"reps":8,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10},"notes":null}]}],
     "created_at":"2026-01-01T00:00:00.000Z","updated_at":"2026-01-01T00:00:00.000Z"}
    """# }

    private func strength(_ day: String) -> String { #"""
    {"id":"s-1","client_request_id":null,"performed_on":"\#(day)","type":"strength","notes":"Oberkörper A",
     "exercises":[{"id":"e1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","exercise_equipment":"barbell","position":1,"notes":null,
       "sets":[{"id":"x1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null},{"id":"x2","set_number":2,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null}]}],
     "created_at":"\#(day)T18:00:00.000Z","updated_at":"\#(day)T18:00:00.000Z"}
    """# }

    /// The live workout's bench and a similar press for the swap sheet (issue #276).
    private var bench: String { #"""
    {"id":"barbell-bench-press-medium-grip","user_id":null,"name":"Barbell Bench Press","muscle_group":"chest","kind":"strength","video_url":null,"name_de":"Bankdrücken","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z","muscles":[{"muscle":"chest","role":"primary"},{"muscle":"triceps","role":"secondary"}],"equipment":"barbell","equipment_free":false,"notes":null,"archived_at":null,"measure":"reps","display_name":"Bankdrücken","display_instructions":[]}
    """# }

    private var incline: String { #"""
    {"id":"incline-dumbbell-press","user_id":null,"name":"Incline Dumbbell Press","muscle_group":"chest","kind":"strength","video_url":null,"name_de":"Schrägbankdrücken","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z","muscles":[{"muscle":"chest","role":"primary"},{"muscle":"shoulders","role":"secondary"}],"equipment":"dumbbell","equipment_free":false,"notes":null,"archived_at":null,"measure":"reps","display_name":"Schrägbankdrücken","display_instructions":[]}
    """# }

    private var row: String { #"""
    {"id":"bent-over-barbell-row","user_id":null,"name":"Bent Over Barbell Row","muscle_group":"back","kind":"strength","video_url":null,"name_de":"Rudern vorgebeugt","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z","muscles":[{"muscle":"back","role":"primary"},{"muscle":"biceps","role":"secondary"}],"equipment":"barbell","equipment_free":false,"notes":null,"archived_at":null,"measure":"reps","display_name":"Rudern vorgebeugt","display_instructions":[]}
    """# }

    private var pushUp: String { exerciseJSON(id: "push-up", name: "Push-Up", nameDE: "Liegestütz", muscleGroup: "chest", primaryMuscle: "chest", equipment: "bodyweight", equipmentFree: true) }
    private var plank: String { exerciseJSON(id: "plank", name: "Plank", nameDE: "Unterarmstütz", muscleGroup: "core", primaryMuscle: "abs", equipment: "bodyweight", equipmentFree: true) }
    private var bodyweightSquat: String { exerciseJSON(id: "bodyweight-squat", name: "Bodyweight Squat", nameDE: "Kniebeuge mit Körpergewicht", muscleGroup: "legs", primaryMuscle: "quads", equipment: "bodyweight", equipmentFree: true) }
    private var benchDips: String { exerciseJSON(id: "bench-dips", name: "Bench Dips", nameDE: "Bankdips", muscleGroup: "arms", primaryMuscle: "triceps", equipment: "bodyweight", equipmentFree: false) }

    private func exerciseJSON(
        id: String, name: String, nameDE: String, muscleGroup: String, primaryMuscle: String,
        equipment: String, equipmentFree: Bool, measure: String = "reps", kind: String = "strength"
    ) -> String {
        let object: [String: Any] = [
            "id": id, "user_id": NSNull(), "name": name, "muscle_group": muscleGroup, "kind": kind,
            "video_url": NSNull(), "name_de": nameDE, "instructions": [], "instructions_de": [],
            "image_count": 0, "created_at": "2026-01-01T00:00:00.000Z",
            "muscles": [["muscle": primaryMuscle, "role": "primary"]],
            "equipment": equipment, "equipment_free": equipmentFree, "notes": NSNull(),
            "archived_at": NSNull(), "measure": measure, "display_name": nameDE, "display_instructions": [],
        ]
        let data = (try? JSONSerialization.data(withJSONObject: object)) ?? Data()
        return String(data: data, encoding: .utf8) ?? "{}"
    }

    private var demoExerciseRows: [(id: String, equipment: String, equipmentFree: Bool, json: String)] {
        [
            ("barbell-bench-press-medium-grip", "barbell", false, bench),
            ("incline-dumbbell-press", "dumbbell", false, incline),
            ("bent-over-barbell-row", "barbell", false, row),
            ("push-up", "bodyweight", true, pushUp),
            ("plank", "bodyweight", true, plank),
            ("bodyweight-squat", "bodyweight", true, bodyweightSquat),
            ("bench-dips", "bodyweight", false, benchDips),
        ]
    }

    /// Full and summary lists both come from here; `gym=active` only narrows the membership demo,
    /// which the app uses for ranking and hints without replacing its unfiltered list.
    private func exercisesBody(gymActive: Bool) -> String {
        let rows = demoExerciseRows
        let visible: [(id: String, equipment: String, equipmentFree: Bool, json: String)]
        if gymActive, let filter = DemoGyms.shared.activeFilter() {
            visible = rows.filter { row in
                if filter.deny.contains(row.id) { return false }
                if filter.allow.contains(row.id) { return true }
                if !filter.hasEquipment { return true }
                if row.equipmentFree { return true }
                return filter.coarse.contains(row.equipment)
            }
        } else {
            visible = rows
        }
        let payloads = visible.map { row -> String in
            guard DemoGyms.oldCatalog else { return row.json }
            // Parse out the optional key wherever dictionary serialization placed it.
            return row.json
                .replacingOccurrences(of: #","equipment_free":(true|false)"#, with: "", options: .regularExpression)
                .replacingOccurrences(of: #""equipment_free":(true|false),?"#, with: "", options: .regularExpression)
        }
        return #"{"exercises":["# + payloads.joined(separator: ",") + "]}"
    }

    /// The same exercise as the similar route returns it, with the rank fields the app reads.
    private var inclineWithRank: String {
        let exercise = incline.trimmingCharacters(in: .whitespacesAndNewlines)
        return String(exercise.dropLast()) + #","shared_secondary":1,"last_used_on":"\#(day(-1))"}"#
    }

    /// Normally yesterday's finished plan (#228). The planned demo uses it before the workout.
    /// Two bodyweight workouts and one with a band, in different sections.
    private var readyWorkouts: String {
        func workout(_ id: String, _ title: String, _ categories: String, _ requires: String, _ minutes: Int) -> String {
            #"{"id":"\#(id)","title":"\#(title)","description":null,"display_title":"\#(title)","display_description":null,"categories":\#(categories),"requires":\#(requires),"estimated_minutes":\#(minutes),"exercises":[{"id":"\#(id)-1","exercise_id":"bodyweight-squat","exercise_name":"Bodyweight Squat","exercise_name_de":"Kniebeuge mit Körpergewicht","exercise_display_name":"Kniebeuge mit Körpergewicht","exercise_measure":"reps","exercise_equipment":"bodyweight","position":1,"sets":3,"reps":12,"rest_seconds":60,"duration_s":null},{"id":"\#(id)-2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","exercise_display_name":"Unterarmstütz","exercise_measure":"time","exercise_equipment":"bodyweight","position":2,"sets":2,"reps":1,"rest_seconds":60,"duration_s":30}]}"#
        }
        let all = [
            workout("zuhause-ganzkoerper-15", "Zuhause Ganzkörper 15 min", #"["home","full_body"]"#, "[]", 15),
            workout("zuhause-core-10", "Core 10 min", #"["core","home"]"#, "[]", 10),
            workout("zuhause-band-15", "Band Oberkörper 15 min", #"["home","upper_body"]"#, #"["band"]"#, 15),
        ]
        return #"{"ready_workouts":["# + all.joined(separator: ",") + "]}"
    }

    /// What `POST /api/ready-workouts/:id/plan` answers: a plan for today.
    var readyPlan: String { #"""
    {"id":"p-ready","client_request_id":"app-ready","planned_on":"\#(day(0))","title":"Zuhause Ganzkörper 15 min","notes":null,"status":"planned","session_id":null,
     "exercises":[{"id":"pr1","exercise_id":"bodyweight-squat","exercise_name":"Bodyweight Squat","exercise_name_de":"Kniebeuge mit Körpergewicht","exercise_equipment":"bodyweight","position":1,"notes":null,
       "sets":[{"id":"prs1","set_number":1,"reps":12,"weight_kg":null,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null}]}],
     "created_at":"\#(day(0))T06:00:00.000Z","updated_at":"\#(day(0))T06:00:00.000Z"}
    """# }

    private var plan: String {
        let day = day(demo == .planned ? 0 : -1)
        let state = demo == .planned ? #""status":"planned","session_id":null"# : #""status":"done","session_id":"s-1""#
        return #"""
    {"id":"p-1","client_request_id":null,"planned_on":"\#(day)","title":"Oberkörper A","notes":null,\#(state),
     "exercises":[{"id":"pe1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","exercise_equipment":"barbell","position":1,"notes":null,
       "sets":[{"id":"ps1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]},
      {"id":"pe2","exercise_id":"bent-over-barbell-row","exercise_name":"Bent Over Barbell Row","exercise_name_de":"Rudern vorgebeugt","position":2,"notes":null,
       "sets":[{"id":"ps2","set_number":1,"reps":10,"weight_kg":50,"rest_seconds":90,"duration_s":null,"distance_m":null,"level":null}]}],
     "created_at":"\#(day)T06:00:00.000Z","updated_at":"\#(day)T18:00:00.000Z"}
    """# }

    private func bike(_ day: String) -> String { #"""
    {"id":"b-1","client_request_id":null,"performed_on":"\#(day)","type":"bike","notes":null,"duration_min":62,"distance_km":28.4,"kcal":null,
     "created_at":"\#(day)T08:15:42.000Z","updated_at":"\#(day)T08:15:42.000Z"}
    """# }

    private func swim(_ day: String) -> String { #"""
    {"id":"w-1","client_request_id":null,"performed_on":"\#(day)","type":"swim","notes":null,"duration_min":40,"distance_m":1500,"pool_length_m":25,"kcal":null,
     "created_at":"\#(day)T07:00:00.000Z","updated_at":"\#(day)T07:00:00.000Z"}
    """# }
}
#endif
