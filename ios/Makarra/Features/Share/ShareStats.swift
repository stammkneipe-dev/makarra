import Foundation

/// The numbers on a shared workout photo (ADR-007). Built from the saved workout at once; records
/// and the week arrive after `WorkoutShareModel.load()`.
struct WorkoutShareStats: Sendable, Equatable {
    struct TopExercise: Sendable, Equatable, Identifiable {
        let id: String
        let name: String
        let best: SetEntry
    }

    /// A set that beats every earlier set of the exercise: more weight, or equal weight and more reps.
    struct Record: Sendable, Equatable, Identifiable {
        let id: String
        let name: String
        let set: SetEntry
        let previous: SetEntry
        /// True when the history window (newest 100 sessions) was full and older sessions could
        /// not be compared; the overlay labels it as a bounded comparison (finding #50).
        var bounded = false
    }

    struct Week: Sendable, Equatable {
        /// Monday to Sunday, timed relative to the workout's day, so later days read as still to come.
        let days: [KraftStats.WeekDay]
        let done: Int
        let target: Int?
        /// "diese Woche" or "in KW 47".
        let label: String
    }

    let date: CalendarDate
    /// Only known right after "Training beenden"; the API stores no duration.
    let durationSeconds: Int?
    let volumeKg: Double
    /// Every strength exercise in workout order, for the Minimal picker; cardio is left out.
    let exercises: [TopExercise]
    let top: [TopExercise]
    var records: [Record] = []
    var week: Week?

    init(workout: StrengthWorkout, durationSeconds: Int?) {
        date = workout.performedOn
        self.durationSeconds = durationSeconds
        volumeKg = ShareStats.volume(workout)
        exercises = ShareStats.strengthExercises(workout)
        top = ShareStats.topExercises(workout)
    }

    /// The exercise Minimal shows: the picked one, else the one with the most volume.
    func featured(_ chosen: String?) -> TopExercise? {
        exercises.first { $0.id == chosen } ?? top.first
    }
}

/// Pure helpers behind `WorkoutShareStats`.
enum ShareStats {
    /// Numbers on the image follow the phone's language, like the rest of the app (#52).
    static var locale: Locale { .current }
    static let topLimit = 3
    /// Server maximum for `GET /api/exercises/:id/history`; a full page means older sessions may
    /// exist outside the comparison window.
    static let historyLimit = 100

    /// Sets of strength exercises; cardio intervals carry no load (ADR-005).
    static func strengthSets(_ exercise: WorkoutExercise) -> [SetEntry] {
        exercise.sets.filter { $0.cardio == nil }
    }

    /// Weight times reps over every strength set.
    static func volume(_ workout: StrengthWorkout) -> Double {
        workout.exercises.flatMap(strengthSets).reduce(0) { $0 + $1.weightKg * Double($1.reps) }
    }

    /// The strength exercises in workout order, each with its heaviest set.
    static func strengthExercises(_ workout: StrengthWorkout) -> [WorkoutShareStats.TopExercise] {
        workout.exercises.compactMap { exercise in
            KraftStats.heaviestSet(strengthSets(exercise)).map {
                WorkoutShareStats.TopExercise(id: exercise.id, name: exercise.displayName, best: $0)
            }
        }
    }

    /// The strength exercises with the most volume, each with its heaviest set. Equal volume keeps workout order.
    static func topExercises(_ workout: StrengthWorkout, limit: Int = topLimit) -> [WorkoutShareStats.TopExercise] {
        let ranked = workout.exercises.enumerated().compactMap { index, exercise -> (Int, Double, WorkoutShareStats.TopExercise)? in
            let sets = strengthSets(exercise)
            guard let best = KraftStats.heaviestSet(sets) else { return nil }
            let volume = sets.reduce(0) { $0 + $1.weightKg * Double($1.reps) }
            return (index, volume, WorkoutShareStats.TopExercise(id: exercise.id, name: exercise.displayName, best: best))
        }
        return ranked
            .sorted { $0.1 != $1.1 ? $0.1 > $1.1 : $0.0 < $1.0 }
            .prefix(limit)
            .map(\.2)
    }

    /// Exercises whose heaviest set beats the heaviest set of every earlier session in `histories`
    /// (keyed by exercise ID). `histories` is newest first; when the current session is anchored in
    /// it, entries after the anchor are the earlier sessions (same-day sessions included with the
    /// server's created-at order). `allTimeBests` from `GET /api/exercises/:id/personal-best`
    /// rejects a "record" whose all-time best is heavier or tied outside the newest 100 sessions.
    /// An exercise without earlier sets has nothing to beat, so its first session is no record;
    /// equalling the old best is none either.
    static func records(
        _ workout: StrengthWorkout,
        histories: [String: ExerciseHistory],
        allTimeBests: [String: PersonalBest] = [:]
    ) -> [WorkoutShareStats.Record] {
        workout.exercises.compactMap { exercise in
            guard let best = KraftStats.heaviestSet(strengthSets(exercise)),
                  let history = histories[exercise.exerciseID]
            else { return nil }
            let entries = history.entries
            let earlierEntries: [ExerciseHistory.Entry]
            if let currentIndex = entries.firstIndex(where: { $0.sessionID == workout.id }) {
                earlierEntries = entries[entries.index(after: currentIndex)...].filter { $0.performedOn <= workout.performedOn }
            } else {
                // Without the current session's position, another session on the same date cannot
                // be ordered reliably; suppress rather than call a later workout "earlier".
                if entries.contains(where: { $0.performedOn == workout.performedOn }) { return nil }
                earlierEntries = entries.filter { $0.performedOn < workout.performedOn }
            }
            let earlier = earlierEntries.flatMap(\.sets)
            guard let previous = KraftStats.heaviestSet(earlier),
                  (best.weightKg, best.reps) > (previous.weightKg, previous.reps)
            else { return nil }
            if let allTime = allTimeBests[exercise.exerciseID]?.bestWeight {
                let candidate = (best.weightKg, best.reps)
                let serverBest = (allTime.weightKg, allTime.reps)
                if serverBest > candidate { return nil }
                if serverBest == candidate, allTime.sessionID != workout.id, allTime.performedOn <= workout.performedOn {
                    return nil
                }
            }
            return WorkoutShareStats.Record(
                id: exercise.id, name: exercise.displayName, set: best, previous: previous,
                bounded: entries.count >= Self.historyLimit
            )
        }
    }

    /// The workout's ISO week up to its day. `sessions` may miss the workout itself (a page cut, a
    /// list loaded before the save); it is counted anyway.
    static func week(_ workout: StrengthWorkout, sessions: [Workout], target: Int?, today: CalendarDate) -> WorkoutShareStats.Week {
        let weekStart = workout.performedOn.isoWeekStart
        var inWeek = sessions.filter { $0.performedOn >= weekStart && $0.performedOn <= workout.performedOn }
        if !inWeek.contains(where: { $0.id == workout.id }) { inWeek.append(.strength(workout)) }
        let done = inWeek.filter { if case .strength = $0 { true } else { false } }.count
        let label = weekStart == today.isoWeekStart ? String(localized: "diese Woche") : String(localized: "in KW \(KraftStats.isoWeekNumber(workout.performedOn))")
        return WorkoutShareStats.Week(
            days: KraftStats.weekDays(inWeek, today: workout.performedOn),
            done: done,
            target: target,
            label: label
        )
    }

    /// "48 min" or "1 h 05 min".
    static func duration(_ seconds: Int) -> String {
        let minutes = max(0, seconds) / 60
        guard minutes >= 60 else { return String(localized: "\(minutes) min") }
        let rest = minutes % 60
        return "\(minutes / 60) h \(rest < 10 ? "0" : "")\(rest) min"
    }

    /// "2,2 t": the weight moved in tonnes, one decimal, German separators. A raw "2.180 kg" read
    /// as a huge, unclear number; tonnes say "a car's worth" at a glance.
    static func moved(_ kg: Double) -> String {
        (max(0, kg) / 1_000).formatted(.number.precision(.fractionLength(1)).rounded(rule: .toNearestOrAwayFromZero).locale(locale)) + " t"
    }

    /// "48 min · 2,2 t bewegt"; either part drops out when unknown or zero.
    static func details(durationSeconds: Int?, movedKg: Double) -> String {
        [durationSeconds.map(duration), movedKg > 0 ? String(localized: "\(moved(movedKg)) bewegt") : nil]
            .compactMap(\.self)
            .joined(separator: " · ")
    }

    /// "30 kg × 10": the load first, as lifters say it.
    static func set(_ set: SetEntry) -> String {
        "\(LogFormat.loadKg(set.weightKg, locale: locale)) × \(set.reps)"
    }

    /// "Mittwoch, 2. Dezember 2026". Absolute, because the image outlives "Heute".
    static func date(_ date: CalendarDate) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        calendar.locale = locale
        guard let day = calendar.date(from: DateComponents(year: date.year, month: date.month, day: date.day)) else { return date.description }
        return day.formatted(Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone).weekday(.wide).day().month(.wide).year())
    }
}
