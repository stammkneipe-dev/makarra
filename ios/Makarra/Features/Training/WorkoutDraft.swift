import CryptoKit
import Foundation

/// The workout in progress. It is saved after every change and sent as one `POST /api/sessions`
/// only when Henry finishes, so a flaky gym connection loses nothing and a retry cannot double it.
struct WorkoutDraft: Codable, Sendable, Equatable {
    struct DraftSet: Codable, Sendable, Equatable, Identifiable {
        let id: UUID
        var reps: Int
        var weightKg: Double?
        var restSeconds: Int
        var done: Bool
        /// Set on a cardio set; checking it off counts this interval down instead of a rest.
        /// Optional, so drafts saved before cardio still load.
        var cardio: CardioInterval?
        /// True on a warm-up strength set (ADR-009). Optional, so drafts saved before warm-ups load.
        var warmup: Bool?
        /// Seconds of a time set (ADR-016): the target until the stopwatch stops, then the time held.
        /// Optional, so drafts saved before time sets load.
        var hold: Int?
        /// Set type, RPE and RIR (issue #288); optional, so drafts saved before them load.
        var setType: SetType? = nil
        var rpe: Double? = nil
        var rir: Int? = nil

        var isWarmup: Bool { warmup == true }

        /// A set type other than normal or any rating (#288): the row's effort icon fills.
        var hasEffort: Bool { (setType ?? .normal) != .normal || rpe != nil || rir != nil }

        /// The reps the set row and its adjuster step within.
        static let repsRange = 1...100

        /// Time and cardio sets run on the stopwatch; "Stopp" writes their time (issue #93).
        var usesStopwatch: Bool { hold != nil || cardio != nil }

        /// The planned seconds the stopwatch gongs at.
        var targetSeconds: Int? { hold ?? cardio?.durationS }

        static func cardioStarter() -> DraftSet {
            DraftSet(id: UUID(), reps: 1, weightKg: nil, restSeconds: 0, done: false, cardio: .starter)
        }

        static func holdStarter(restSeconds: Int) -> DraftSet {
            DraftSet(id: UUID(), reps: 1, weightKg: nil, restSeconds: restSeconds, done: false, hold: HoldFormat.starter)
        }
    }

    /// A stopwatch counting a time or cardio set up from `startedAt` (issue #93). Only its start is
    /// stored, so it stays right in the background, on the lock screen, and on the watch.
    struct Stopwatch: Codable, Sendable, Equatable {
        let exerciseID: UUID
        let setID: UUID
        let startedAt: Date
        /// The planned seconds; the gong plays once there and the stopwatch keeps counting.
        let targetS: Int?
        /// True once the target cue played.
        var cued: Bool

        var targetAt: Date? { targetS.map { startedAt.addingTimeInterval(TimeInterval($0)) } }

        /// Whole seconds since the start, within what the API stores.
        func elapsed(at now: Date) -> Int {
            min(Self.maxSeconds, max(1, Int(now.timeIntervalSince(startedAt).rounded())))
        }

        static let maxSeconds = 36_000
    }

    struct DraftExercise: Codable, Sendable, Equatable, Identifiable {
        let id: UUID
        let exerciseID: String
        let name: String
        let notes: String?
        var sets: [DraftSet]
        /// Equipment raw value (ADR-029); optional, so drafts saved before it load.
        var equipmentRaw: String?
        /// Same number as the neighbors: one superset (ADR-012). Optional, so older drafts load.
        var superset: Int?

        var equipment: ExerciseEquipment? { equipmentRaw.flatMap(ExerciseEquipment.init(rawValue:)) }
        /// Work sets that left this entry in an earlier swap (issue #276), so its rounds still line
        /// up with the superset partners. Optional, so older drafts load.
        var roundOffset: Int? = nil
        /// Set on the entry that took over the open sets of another exercise (issue #276): the
        /// catalog id it replaced. Optional, so older drafts load; the session still logs both.
        var replacesExerciseID: String? = nil
    }

    static let defaultRestSeconds = 120

    /// Server caps for one logged strength session (`src/schemas.ts`, `src/set-schemas.ts`).
    static let maxWarmupSets = 10
    static let maxWorkSets = 100
    static let maxLoggedExercises = 50

    /// Created once when the workout starts; every retry of the final post reuses it.
    let clientRequestID: String
    let planID: String?
    let title: String
    let performedOn: CalendarDate
    var exercises: [DraftExercise]
    var rest = RestTimer()
    /// Set when the workout starts; the Health export runs from here to "Training beenden".
    /// Optional so drafts saved before this field still load.
    var startedAt: Date?
    /// Who writes the Health workout (ADR-014). Nil in drafts saved before the watch recorded;
    /// those behave like `.phone`.
    var recorder: HealthRecorder?
    /// The running stopwatch, nil when none runs.
    var stopwatch: Stopwatch?
    /// Watch command ids already committed into this draft (#5, #10). Optional and persisted with
    /// the draft, so a replay after a phone relaunch is acknowledged without applying it twice.
    var appliedWatchCommands: [UUID]? = nil
    /// The account that owns the draft (issue: cross-account draft leak). Optional so old drafts load.
    var owner: String?
    /// The server's started_at of this plan, kept with the draft so a relaunch can still cancel the
    /// exact start it saw. Optional, so drafts saved before plan editing load.
    var planStartedAt: Date?
    /// Frozen at the first finish attempt so a retry keeps the original Health duration (#9).
    var endedAt: Date?
    /// The payload sent by the first finish attempt; retries replay it and newer edits are
    /// reconciled onto the saved session afterwards (#25).
    var submitted: Submitted?
    /// True once the phone recorder saved the Health workout at the frozen end (#9), so a retry
    /// uploads only and does not write Health again.
    var healthSaved: Bool?

    static func from(plan: Plan, performedOn: CalendarDate, clientRequestID: String) -> WorkoutDraft {
        WorkoutDraft(
            clientRequestID: clientRequestID,
            planID: plan.id,
            title: plan.title,
            performedOn: performedOn,
            exercises: plan.exercises.map { exercise in
                DraftExercise(
                    id: UUID(),
                    exerciseID: exercise.exerciseID,
                    name: exercise.displayName,
                    notes: exercise.notes,
                    sets: (exercise.warmupSets + exercise.sets).map {
                        let timed = exercise.isTimed
                        return DraftSet(
                            id: UUID(), reps: timed ? 1 : $0.reps, weightKg: $0.weightKg, restSeconds: $0.restSeconds, done: false,
                            cardio: timed ? nil : $0.cardio, warmup: $0.warmup ? true : nil,
                            hold: timed ? ($0.durationS ?? HoldFormat.starter) : nil
                        )
                    },
                    equipmentRaw: exercise.exerciseEquipmentRaw,
                    superset: exercise.superset
                )
            }
        )
    }

    static func free(performedOn: CalendarDate, clientRequestID: String) -> WorkoutDraft {
        WorkoutDraft(clientRequestID: clientRequestID, planID: nil, title: String(localized: "Freies Training"), performedOn: performedOn, exercises: [])
    }

    var doneSetCount: Int {
        exercises.reduce(0) { count, exercise in count + exercise.sets.filter(\.done).count }
    }

    /// Completed sets without warm-ups: what the finish button counts, like every stat does.
    var doneWorkSetCount: Int {
        exercises.reduce(0) { count, exercise in count + exercise.sets.filter { $0.done && !$0.isWarmup }.count }
    }

    /// "Training beenden" needs a completed work set: warm-ups alone are no workout volume (#137).
    var canFinish: Bool { doneWorkSetCount > 0 }

    /// Seconds of the completed cardio sets.
    var cardioSeconds: Int {
        exercises.reduce(0) { total, exercise in
            total + exercise.sets.filter(\.done).reduce(0) { $0 + ($1.cardio?.durationS ?? 0) }
        }
    }

    /// Only completed sets are logged, warm-ups apart from work sets. A set without a weight is
    /// bodyweight and goes in as 0 kg; a cardio set goes in as its interval, a time set as its
    /// seconds. An exercise with only warm-ups done is logged too.
    func newWorkout() -> NewWorkout? {
        let logged = exercises.compactMap { exercise -> NewWorkoutExercise? in
            let done = exercise.sets.filter(\.done)
            let body = { (set: DraftSet) -> RatedSet in
                let base: NewSet = if let seconds = set.hold {
                    .hold(seconds: seconds, weightKg: set.weightKg ?? 0)
                } else {
                    set.cardio.map(NewSet.cardio) ?? .strength(reps: set.reps, weightKg: set.weightKg ?? 0)
                }
                return RatedSet(base, setType: set.setType, rpe: set.rpe, rir: set.rir)
            }
            let warmups = done.filter(\.isWarmup).map(body)
            let sets = done.filter { !$0.isWarmup }.map(body)
            guard !warmups.isEmpty || !sets.isEmpty else { return nil }
            return NewWorkoutExercise(exerciseID: exercise.exerciseID, notes: nil, superset: exercise.superset, warmupSets: warmups, sets: sets)
        }
        guard !logged.isEmpty else { return nil }
        return .strength(clientRequestID: clientRequestID, performedOn: performedOn, notes: planID == nil ? nil : title, exercises: logged)
    }

    /// Starts the stopwatch on an open time or cardio set; a running rest ends, the set comes first.
    @discardableResult
    mutating func startStopwatch(exerciseID: UUID, setID: UUID, now: Date) -> Bool {
        guard stopwatch == nil, let exercise = exercises.first(where: { $0.id == exerciseID }),
              let set = exercise.sets.first(where: { $0.id == setID }), !set.done, set.usesStopwatch
        else { return false }
        rest.skip()
        stopwatch = Stopwatch(exerciseID: exerciseID, setID: setID, startedAt: now, targetS: set.targetSeconds, cued: false)
        return true
    }

    /// Stops the stopwatch and writes the counted seconds into its set, which stays open; the caller
    /// checks it off. Nil when none runs.
    mutating func stopStopwatch(now: Date) -> (exerciseID: UUID, setID: UUID)? {
        guard let running = stopwatch else { return nil }
        stopwatch = nil
        guard let exercise = exercises.firstIndex(where: { $0.id == running.exerciseID }),
              let set = exercises[exercise].sets.firstIndex(where: { $0.id == running.setID })
        else { return nil }
        let seconds = running.elapsed(at: now)
        if exercises[exercise].sets[set].hold != nil {
            exercises[exercise].sets[set].hold = seconds
        } else {
            exercises[exercise].sets[set].cardio?.durationS = seconds
        }
        return (running.exerciseID, running.setID)
    }

}

protocol DraftStore: Sendable {
    func load() -> WorkoutDraft?
    /// Throws when the draft did not reach the disk; the caller keeps it in memory and retries.
    func save(_ draft: WorkoutDraft?) throws(DraftSaveError)
    /// Moves the stored draft out of the shared slot into one account's quarantine (#2).
    func quarantine(owner: String) throws(DraftSaveError)
    /// Brings back an account's quarantined draft, if one exists, into the active slot.
    func restoreQuarantined(owner: String) throws(DraftSaveError) -> WorkoutDraft?
    /// Endings and fallback records the watch has not acknowledged yet (#6, #7).
    func loadWatchPending() -> WatchPendingState
    func saveWatchPending(_ state: WatchPendingState)
}

extension DraftStore {
    func quarantine(owner: String) throws(DraftSaveError) {}
    func restoreQuarantined(owner: String) throws(DraftSaveError) -> WorkoutDraft? { nil }
    func loadWatchPending() -> WatchPendingState { WatchPendingMemory.shared.load(store: self) }
    func saveWatchPending(_ state: WatchPendingState) { WatchPendingMemory.shared.save(state, store: self) }
}

/// The draft could not be written or removed, for example on a full disk (#134).
struct DraftSaveError: Error, Equatable {
    let detail: String
}

/// The draft as one JSON file in Application Support.
struct FileDraftStore: DraftStore {
    private let url: URL

    init(fileName: String = "workout-draft.json") {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? FileManager.default.temporaryDirectory
        self.init(url: base.appending(path: fileName))
    }

    init(url: URL) {
        self.url = url
    }

    private func quarantineURL(owner: String) -> URL {
        let digest = SHA256.hash(data: Data(owner.utf8)).map { String(format: "%02x", $0) }.joined()
        return url.deletingLastPathComponent().appending(path: url.lastPathComponent + "." + digest + ".quarantine")
    }

    func load() -> WorkoutDraft? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? MakarraJSON.decode(WorkoutDraft.self, from: data)
    }

    func save(_ draft: WorkoutDraft?) throws(DraftSaveError) {
        do {
            guard let draft else {
                guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else { return }
                try FileManager.default.removeItem(at: url)
                return
            }
            try MakarraJSON.encode(draft).write(to: url, options: .atomic)
        } catch {
            throw DraftSaveError(detail: error.localizedDescription)
        }
    }

    private var pendingURL: URL {
        url.deletingLastPathComponent().appending(path: "watch-pending.json")
    }

    func loadWatchPending() -> WatchPendingState {
        guard let data = try? Data(contentsOf: pendingURL),
              let state = try? MakarraJSON.decode(WatchPendingState.self, from: data)
        else { return WatchPendingState() }
        return state
    }

    func saveWatchPending(_ state: WatchPendingState) {
        do {
            guard !state.isEmpty else {
                if FileManager.default.fileExists(atPath: pendingURL.path(percentEncoded: false)) {
                    try FileManager.default.removeItem(at: pendingURL)
                }
                return
            }
            try FileManager.default.createDirectory(at: pendingURL.deletingLastPathComponent(), withIntermediateDirectories: true)
            try MakarraJSON.encode(state).write(to: pendingURL, options: .atomic)
        } catch {
            // An ending or fallback stays pending in memory; the next save retries the file.
        }
    }

    func quarantine(owner: String) throws(DraftSaveError) {
        let destination = quarantineURL(owner: owner)
        do {
            let manager = FileManager.default
            guard manager.fileExists(atPath: url.path(percentEncoded: false)) else { return }
            if manager.fileExists(atPath: destination.path(percentEncoded: false)) {
                try manager.removeItem(at: destination)
            }
            try manager.moveItem(at: url, to: destination)
        } catch {
            throw DraftSaveError(detail: error.localizedDescription)
        }
    }

    func restoreQuarantined(owner: String) throws(DraftSaveError) -> WorkoutDraft? {
        let source = quarantineURL(owner: owner)
        let manager = FileManager.default
        guard manager.fileExists(atPath: source.path(percentEncoded: false)) else { return nil }
        do {
            if !manager.fileExists(atPath: url.path(percentEncoded: false)) {
                try manager.moveItem(at: source, to: url)
            }
            guard let data = try? Data(contentsOf: url) else { return nil }
            return try? MakarraJSON.decode(WorkoutDraft.self, from: data)
        } catch {
            throw DraftSaveError(detail: error.localizedDescription)
        }
    }
}
