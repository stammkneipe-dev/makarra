import Foundation

/// Every Trainingsplan text with a number in it, in one place; numbers follow the device (#52).
enum ProgramFormat {
    static var locale: Locale { .current }

    /// "62,5 kg", "60 kg".
    static func kg(_ value: Double) -> String {
        number(value) + " kg"
    }

    static func session(_ number: Int, of total: Int) -> String {
        String(localized: "Einheit \(number) von \(total)")
    }

    static func week(_ number: Int, of total: Int) -> String {
        String(localized: "Woche \(number) von \(total)")
    }

    /// "3× pro Woche · 8 Wochen".
    static func frequency(sessionsPerWeek: Int, weeks: Int) -> String {
        String(localized: "\(sessionsPerWeek)× pro Woche · \(weeks) Wochen")
    }

    /// "3 × 5", "3 × 8–12" for a double progression, "3 × 1:00" for a timed set.
    static func sets(_ exercise: ProgramExercise) -> String {
        if let duration = exercise.durationS {
            return "\(exercise.sets) × \(CardioFormat.duration(duration))"
        }
        if case .double(let repMin, let repMax, _, _, _) = exercise.progression {
            return String(localized: "\(exercise.sets) × \(repMin)–\(repMax)")
        }
        return "\(exercise.sets) × \(exercise.reps)"
    }

    /// How the target moves, in words; never only a color or an arrow.
    static func rule(_ rule: ProgressionRule) -> String {
        switch rule {
        case .none, .unknown:
            String(localized: "bleibt gleich")
        case .linear(let increment, _, _):
            String(localized: "+\(kg(increment)), wenn alle Sätze sitzen")
        case .double(_, let repMax, let increment, _, _):
            increment > 0
                ? String(localized: "bis \(repMax) Wdh., dann +\(kg(increment))")
                : String(localized: "bis \(repMax) Wdh.")
        }
    }

    static func rises(_ rule: ProgressionRule) -> Bool {
        switch rule {
        case .linear, .double: true
        case .none, .unknown: false
        }
    }

    static func experience(_ experience: ProgramExperience) -> String? {
        switch experience {
        case .beginner: String(localized: "Einsteiger")
        case .intermediate: String(localized: "Fortgeschritten")
        case .unknown: nil
        }
    }

    static func equipment(_ equipment: ProgramEquipment) -> String {
        switch equipment {
        case .gym: String(localized: "Studio")
        case .dumbbells: String(localized: "Kurzhanteln")
        case .home: String(localized: "Zuhause")
        }
    }

    /// "ca. 15 min".
    static func minutes(_ minutes: Int) -> String {
        String(localized: "ca. \(minutes) min")
    }

    /// "ohne Geräte" for bodyweight only, else what it needs: "braucht Kurzhantel, Kettlebell".
    static func requires(_ requires: [ExerciseEquipment]) -> String {
        if requires.isEmpty { return String(localized: "ohne Geräte") }
        let names = requires.map { String(localized: $0.label) }.formatted(.list(type: .and).locale(locale))
        return String(localized: "braucht \(names)")
    }

    static func deload(percent: Int) -> String {
        String(localized: "Leichtere Woche: \(percent) % Gewicht")
    }

    /// "Woche 5, 70 % Gewicht".
    static func deloadWeek(_ week: Int, percent: Int) -> String {
        String(localized: "Woche \(week), \(percent) % Gewicht")
    }

    /// "60 → 97,5 kg (+37,5 kg)"; without a start weight only the last weight.
    static func lift(_ lift: ProgramLiftResult) -> String? {
        guard let last = lift.lastLiftedKg else { return nil }
        guard let start = lift.startWeightKg else { return kg(last) }
        let gained = lift.gainedKg ?? last - start
        let sign = gained < 0 ? "−" : "+"
        return "\(number(start)) → \(kg(last)) (\(sign)\(kg(abs(gained))))"
    }

    static func moved(_ kg: Double) -> String {
        String(localized: "\(ShareStats.moved(kg)) bewegt")
    }

    static func sessionsDone(_ count: Int) -> String {
        String(localized: "\(count) Einheiten erledigt")
    }

    /// "montags", "montags und donnerstags": when a routine plans too.
    static func adverbial(_ days: [Weekday], locale: Locale = ProgramFormat.locale) -> String {
        days.sorted().map(adverb).formatted(.list(type: .and).locale(locale))
    }

    private static func adverb(_ day: Weekday) -> String {
        switch day {
        case .monday: String(localized: "montags")
        case .tuesday: String(localized: "dienstags")
        case .wednesday: String(localized: "mittwochs")
        case .thursday: String(localized: "donnerstags")
        case .friday: String(localized: "freitags")
        case .saturday: String(localized: "samstags")
        case .sunday: String(localized: "sonntags")
        }
    }

    private static func number(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(0...2)).grouping(.never).locale(locale))
    }
}
