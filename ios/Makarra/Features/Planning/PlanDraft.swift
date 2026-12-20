import Foundation

/// One exercise in the planning sheet. A strength exercise has lifts, a cardio exercise intervals
/// (ADR-005); the kind is fixed when the item is made, so a set can never mix the two. Reps,
/// weight, and the interval apply to every set of the item.
struct PlanItem: Equatable, Identifiable, Sendable {
    struct Lift: Equatable, Sendable {
        var reps: Int
        var weightKg: Double?
        var restSeconds: Int
        /// A timed warm-up's hold seconds (ADR-016, #51); nil for a rep warm-up.
        var holdSeconds: Int? = nil
    }

    struct Interval: Equatable, Sendable {
        var interval: CardioInterval
        var restSeconds: Int
    }

    /// A target hold of a time exercise (ADR-016): seconds and an optional plate.
    struct Hold: Equatable, Sendable {
        var seconds: Int
        var weightKg: Double?
        var restSeconds: Int
    }

    enum Targets: Equatable, Sendable {
        case strength([Lift])
        case hold([Hold])
        case cardio([Interval])
    }

    /// A set as the API returns it in a plan, template, or session.
    typealias SourceSet = (reps: Int, weightKg: Double?, restSeconds: Int, cardio: CardioInterval?)

    static let defaultRest = 120
    static let defaultReps = 8
    static let defaultSets = 3
    static let setRange = 1...20
    static let repsRange = 1...100

    let id: UUID
    private(set) var exerciseID: String
    private(set) var name: String
    private(set) var targets: Targets
    /// Warm-ups before the strength or hold sets (ADR-009); always empty on a cardio item.
    var warmups: [Lift] = [] {
        didSet { if isCardio { warmups = [] } }
    }
    /// Same number as the neighbors: one superset (ADR-012); always nil on a cardio item.
    var superset: Int? {
        didSet { if isCardio { superset = nil } }
    }

    init(id: UUID = UUID(), exerciseID: String, name: String, targets: Targets, warmups: [Lift] = []) {
        self.id = id
        self.exerciseID = exerciseID
        self.name = name
        if case .cardio = targets {} else { self.warmups = warmups }
        switch targets {
        case .strength(let lifts) where lifts.isEmpty:
            self.targets = .strength([Lift(reps: Self.defaultReps, weightKg: nil, restSeconds: Self.defaultRest)])
        case .cardio(let intervals) where intervals.isEmpty:
            self.targets = .cardio([Interval(interval: .starter, restSeconds: 0)])
        case .hold(let holds) where holds.isEmpty:
            self.targets = .hold([Hold(seconds: HoldFormat.starter, weightKg: nil, restSeconds: Self.defaultRest)])
        default:
            self.targets = targets
        }
    }

    /// A new exercise from the picker: three sets of eight, three 30 s holds, or one five-minute warm-up.
    init<Row: ExerciseRow>(exercise: Row) {
        let targets: Targets = if exercise.kind == .cardio {
            .cardio([Interval(interval: .starter, restSeconds: 0)])
        } else if exercise.measure == .time {
            .hold(Array(repeating: Hold(seconds: HoldFormat.starter, weightKg: nil, restSeconds: Self.defaultRest), count: Self.defaultSets))
        } else {
            .strength(Array(repeating: Lift(reps: Self.defaultReps, weightKg: nil, restSeconds: Self.defaultRest), count: Self.defaultSets))
        }
        self.init(exerciseID: exercise.id, name: exercise.displayName, targets: targets)
    }

    /// A time exercise's sets are holds; else sets with an interval make a cardio item, the others lifts.
    static func targets(_ sets: [SourceSet], timed: Bool = false) -> Targets {
        if timed {
            return .hold(sets.map { Hold(seconds: $0.cardio?.durationS ?? HoldFormat.starter, weightKg: $0.weightKg, restSeconds: $0.restSeconds) })
        }
        let intervals = sets.compactMap { set in set.cardio.map { Interval(interval: $0, restSeconds: set.restSeconds) } }
        if !intervals.isEmpty { return .cardio(intervals) }
        return .strength(sets.map { Lift(reps: $0.reps, weightKg: $0.weightKg, restSeconds: $0.restSeconds) })
    }

    /// For extensions in other files; `targets` stays read-only outside the type.
    mutating func setTargets(_ next: Targets) { targets = next }

    /// "Übung ersetzen": keeps the set count, reps, rest and hold seconds while the new exercise
    /// has the same kind and measure. Weights and warm-ups of the old exercise never carry over:
    /// they belong to that exercise. A different kind starts from its own defaults.
    mutating func replace<Row: ExerciseRow>(with exercise: Row) {
        let keepsTargets = (exercise.kind == .cardio) == isCardio && (exercise.measure == .time) == isTimed
        exerciseID = exercise.id
        name = exercise.displayName
        warmups = []
        guard keepsTargets else {
            targets = PlanItem(exercise: exercise).targets
            return
        }
        switch targets {
        case .strength(var lifts):
            for index in lifts.indices { lifts[index].weightKg = nil }
            targets = .strength(lifts)
        case .hold(var holds):
            for index in holds.indices { holds[index].weightKg = nil }
            targets = .hold(holds)
        case .cardio:
            break
        }
    }

    var isCardio: Bool {
        if case .cardio = targets { return true }
        return false
    }

    var isTimed: Bool {
        if case .hold = targets { return true }
        return false
    }

    /// Adding sets copies the last one; removing drops them from the end.
    var setCount: Int {
        get {
            switch targets {
            case .strength(let lifts): lifts.count
            case .hold(let holds): holds.count
            case .cardio(let intervals): intervals.count
            }
        }
        set {
            let count = min(max(newValue, Self.setRange.lowerBound), Self.setRange.upperBound)
            switch targets {
            case .strength(let lifts): targets = .strength(Self.resized(lifts, to: count))
            case .hold(let holds): targets = .hold(Self.resized(holds, to: count))
            case .cardio(let intervals): targets = .cardio(Self.resized(intervals, to: count))
            }
        }
    }

    /// Reps of a strength item; a cardio set is always one rep.
    var reps: Int {
        get { if case .strength(let lifts) = targets { lifts.first?.reps ?? Self.defaultReps } else { 1 } }
        set {
            guard case .strength(var lifts) = targets else { return }
            let clamped = min(max(newValue, Self.repsRange.lowerBound), Self.repsRange.upperBound)
            for index in lifts.indices { lifts[index].reps = clamped }
            targets = .strength(lifts)
        }
    }

    var weightKg: Double? {
        get {
            switch targets {
            case .strength(let lifts): lifts.first?.weightKg
            case .hold(let holds): holds.first?.weightKg
            case .cardio: nil
            }
        }
        set {
            switch targets {
            case .strength(var lifts):
                for index in lifts.indices { lifts[index].weightKg = newValue }
                targets = .strength(lifts)
            case .hold(var holds):
                for index in holds.indices { holds[index].weightKg = newValue }
                targets = .hold(holds)
            case .cardio: return
            }
        }
    }

    /// The target seconds of a time item; setting it changes every hold. Other items ignore it.
    var holdSeconds: Int {
        get { if case .hold(let holds) = targets { holds.first?.seconds ?? HoldFormat.starter } else { HoldFormat.starter } }
        set {
            guard case .hold(var holds) = targets else { return }
            let clamped = min(max(newValue, HoldFormat.range.lowerBound), HoldFormat.range.upperBound)
            for index in holds.indices { holds[index].seconds = clamped }
            targets = .hold(holds)
        }
    }

    /// The interval of a cardio item; setting it changes every interval. A strength item ignores it.
    var interval: CardioInterval {
        get { if case .cardio(let intervals) = targets { intervals.first?.interval ?? .starter } else { .starter } }
        set {
            guard case .cardio(var intervals) = targets else { return }
            for index in intervals.indices { intervals[index].interval = newValue }
            targets = .cardio(intervals)
        }
    }

    /// The level stepper starts at 0 for an interval without one, like the live training.
    var level: Int {
        get { interval.level ?? 0 }
        set { interval.level = newValue }
    }

    /// "3 × 8 · 60 kg", or "5:00 · Stufe 3" and "4 × 1:00" for cardio, as on a plan card.
    var summary: String {
        switch targets {
        case .strength(let lifts):
            let sameReps = lifts.allSatisfy { $0.reps == reps }
            let sameWeight = lifts.allSatisfy { $0.weightKg == weightKg }
            var text = sameReps ? "\(lifts.count) × \(reps)" : String(localized: "\(lifts.count) Sätze")
            if sameWeight, let weightKg { text += " · \(weightKg.formatted()) kg" }
            return text
        case .hold(let holds):
            guard holds.allSatisfy({ $0.seconds == holdSeconds && $0.weightKg == weightKg }) else { return String(localized: "\(holds.count) Sätze") }
            return "\(holds.count) × " + HoldFormat.hold(seconds: holdSeconds, weightKg: weightKg)
        case .cardio(let intervals):
            guard intervals.allSatisfy({ $0.interval == interval }) else { return String(localized: "\(intervals.count) Intervalle") }
            let text = CardioFormat.interval(interval)
            return intervals.count == 1 ? text : "\(intervals.count) × " + text
        }
    }

    var body: NewTargetExercise {
        let sets: [NewTargetSet] = switch targets {
        case .strength(let lifts): lifts.map { .strength(reps: $0.reps, weightKg: $0.weightKg, restSeconds: $0.restSeconds) }
        case .hold(let holds): holds.map { .hold(seconds: $0.seconds, weightKg: $0.weightKg, restSeconds: $0.restSeconds) }
        case .cardio(let intervals): intervals.map { .cardio($0.interval, restSeconds: $0.restSeconds) }
        }
        let warmupSets: [NewTargetSet] = isCardio ? [] : warmups.map { lift in
            if isTimed {
                .hold(seconds: lift.holdSeconds ?? HoldFormat.starter, weightKg: lift.weightKg, restSeconds: lift.restSeconds)
            } else {
                .strength(reps: lift.reps, weightKg: lift.weightKg, restSeconds: lift.restSeconds)
            }
        }
        return NewTargetExercise(exerciseID: exerciseID, superset: superset, warmupSets: warmupSets, sets: sets)
    }

    private static func resized<T>(_ sets: [T], to count: Int) -> [T] {
        guard let last = sets.last else { return sets }
        if count < sets.count { return Array(sets.prefix(count)) }
        return sets + Array(repeating: last, count: count - sets.count)
    }
}

/// Where the sheet's exercise list came from. A starter is saved as a template only once chosen;
/// a weekly save of an existing template updates it instead of creating another.
enum PlanOrigin: Equatable, Sendable {
    case fresh
    case starter(Starter.ID)
    case template(id: String)
}

/// "Wann" in the sheet.
enum PlanTiming: String, CaseIterable, Identifiable, Sendable {
    case today
    case date
    case weekly

    var id: String { rawValue }

    var title: String {
        switch self {
        case .today: String(localized: "Heute")
        case .date: String(localized: "Datum")
        case .weekly: String(localized: "Jede Woche")
        }
    }
}

/// What a save sends. A plan from a starter also saves the starter as a template.
enum PlanRequest: Equatable, Sendable {
    case plan(NewPlanBody, starter: NewTemplateBody?)
    case createTemplate(NewTemplateBody)
    case updateTemplate(id: String, TemplateUpdate)
}

/// The planning sheet's state, free of SwiftUI so each "Wann" case can be checked against the
/// request body it builds.
struct PlanDraft: Equatable, Sendable {
    static let titleLimit = 120

    var origin: PlanOrigin
    var title: String
    var items: [PlanItem]
    var timing: PlanTiming = .today
    var date: CalendarDate?
    var weekdays: Set<Weekday> = []
    var progressive = true
    /// Made once per sheet, so a retried save replays instead of creating a second plan.
    let requestID: String

    static func newRequestID() -> String { "app-" + UUID().uuidString.lowercased() }

    static let berlin = TimeZone(identifier: "Europe/Berlin") ?? .current

    /// The date picker works on `Date`; the draft keeps the Berlin calendar day. Noon keeps a
    /// daylight-saving switch from moving the day.
    var pickedDay: Date {
        get { date.flatMap(Self.noon) ?? Date() }
        set { date = CalendarDate.today(now: newValue, timeZone: Self.berlin) }
    }

    private static func noon(_ day: CalendarDate) -> Date? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = berlin
        return calendar.date(from: DateComponents(year: day.year, month: day.month, day: day.day, hour: 12))
    }

    static func empty(requestID: String = newRequestID()) -> PlanDraft {
        PlanDraft(origin: .fresh, title: String(localized: "Training"), items: [], requestID: requestID)
    }

    static func repeating(_ workout: StrengthWorkout, requestID: String = newRequestID()) -> PlanDraft {
        let items = workout.exercises.filter { !$0.sets.isEmpty }.map { exercise in
            PlanItem(exerciseID: exercise.exerciseID, name: exercise.displayName, targets: PlanItem.targets(exercise.sets.map {
                ($0.reps, $0.cardio == nil || exercise.isTimed ? $0.weightKg : nil, PlanItem.defaultRest, $0.cardio)
            }, timed: exercise.isTimed), warmups: exercise.warmupSets.map { .init(reps: $0.reps, weightKg: $0.weightKg, restSeconds: WarmupRamp.restSeconds, holdSeconds: exercise.isTimed ? ($0.durationS ?? $0.cardio?.durationS) : nil) })
                .grouped(exercise.superset)
        }
        return PlanDraft(origin: .fresh, title: workout.notes ?? String(localized: "Letztes Training"), items: items, requestID: requestID)
    }

    /// A routine opens on its weekdays and weights; a plain template opens on today.
    static func from(_ template: Template, requestID: String = newRequestID()) -> PlanDraft {
        let items = template.exercises.map { exercise in
            PlanItem(exerciseID: exercise.exerciseID, name: exercise.displayName, targets: PlanItem.targets(exercise.sets.map {
                ($0.reps, $0.weightKg, $0.restSeconds, $0.cardio)
            }, timed: exercise.isTimed), warmups: exercise.warmupSets.map { .init(reps: $0.reps, weightKg: $0.weightKg, restSeconds: $0.restSeconds, holdSeconds: exercise.isTimed ? ($0.durationS ?? $0.cardio?.durationS) : nil) })
                .grouped(exercise.superset)
        }
        var draft = PlanDraft(origin: .template(id: template.id), title: template.title, items: items, requestID: requestID)
        draft.weekdays = Set(template.weekdays)
        draft.progressive = template.weights == .progressive
        draft.timing = template.isRoutine ? .weekly : .today
        return draft
    }

    static func from(_ starter: Starter, requestID: String = newRequestID()) -> PlanDraft {
        PlanDraft(origin: .starter(starter.id), title: starter.title, items: starter.items, requestID: requestID)
    }

    /// An existing plan opened for editing before its start. Its day stays with the plan; moving is
    /// the separate action on the week list, so the timing section is hidden.
    static func from(_ plan: Plan, requestID: String = newRequestID()) -> PlanDraft {
        let items = plan.exercises.map { exercise in
            PlanItem(exerciseID: exercise.exerciseID, name: exercise.displayName, targets: PlanItem.targets(exercise.sets.map {
                ($0.reps, $0.weightKg, $0.restSeconds, $0.cardio)
            }, timed: exercise.isTimed), warmups: exercise.warmupSets.map {
                .init(
                    reps: $0.reps,
                    weightKg: $0.weightKg,
                    restSeconds: $0.restSeconds,
                    holdSeconds: exercise.isTimed ? ($0.durationS ?? $0.cardio?.durationS) : nil)
            })
            .grouped(exercise.superset)
        }
        var draft = PlanDraft(origin: .fresh, title: plan.title, items: items, requestID: requestID)
        draft.timing = .date
        draft.date = plan.plannedOn
        return draft
    }

    var tomorrow: CalendarDate? { CalendarDate.today(now: Date(), timeZone: Self.berlin)?.adding(days: 1) }

    var trimmedTitle: String { title.trimmingCharacters(in: .whitespacesAndNewlines) }

    var canSave: Bool {
        guard !items.isEmpty, !trimmedTitle.isEmpty, trimmedTitle.count <= Self.titleLimit else { return false }
        switch timing {
        case .today: return true
        case .date: return date != nil
        case .weekly: return !weekdays.isEmpty
        }
    }

    func request(today: CalendarDate) -> PlanRequest? {
        guard canSave else { return nil }
        let exercises = items.map(\.body)
        switch timing {
        case .today, .date:
            guard let plannedOn = timing == .today ? today : date else { return nil }
            let plan = NewPlanBody(clientRequestID: requestID, plannedOn: plannedOn, title: trimmedTitle, exercises: exercises)
            return .plan(plan, starter: origin.isStarter ? templateBody(weekdays: [], exercises: exercises) : nil)
        case .weekly:
            let days = weekdays.sorted()
            if case .template(let id) = origin {
                return .updateTemplate(id: id, TemplateUpdate(title: trimmedTitle, weekdays: days, weights: weights, exercises: exercises))
            }
            return .createTemplate(templateBody(weekdays: days, exercises: exercises))
        }
    }

    private var weights: TemplateWeights { progressive ? .progressive : .fixed }

    private func templateBody(weekdays: [Weekday], exercises: [NewTargetExercise]) -> NewTemplateBody {
        NewTemplateBody(clientRequestID: requestID + "-template", title: trimmedTitle, weekdays: weekdays, weights: weights, exercises: exercises)
    }
}

private extension PlanOrigin {
    var isStarter: Bool {
        if case .starter = self { return true }
        return false
    }
}
