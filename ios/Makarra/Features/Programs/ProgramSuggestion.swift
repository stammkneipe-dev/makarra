import Foundation

/// The three onboarding answers. Not stored.
struct ProgramAnswers: Equatable, Sendable {
    enum Frequency: Int, CaseIterable, Identifiable, Sendable {
        case one = 1, two = 2, three = 3, four = 4, fiveToSix = 5

        var id: Int { rawValue }

        var label: String {
            switch self {
            case .one: String(localized: "1×")
            case .two: String(localized: "2×")
            case .three: String(localized: "3×")
            case .four: String(localized: "4×")
            case .fiveToSix: String(localized: "5–6×")
            }
        }
    }

    enum Experience: CaseIterable, Identifiable, Sendable {
        case new, underAYear, overAYear

        var id: Self { self }

        var label: String {
            switch self {
            case .new: String(localized: "Neu dabei")
            case .underAYear: String(localized: "Unter einem Jahr")
            case .overAYear: String(localized: "Über ein Jahr")
            }
        }
    }

    enum Equipment: CaseIterable, Identifiable, Sendable {
        case gym, dumbbells, home

        var id: Self { self }

        var label: String {
            switch self {
            case .gym: String(localized: "Studio")
            case .dumbbells: String(localized: "Nur Kurzhanteln")
            case .home: String(localized: "Zuhause ohne Geräte")
            }
        }
    }

    /// Two, not three: a newcomer should start with a week they can keep.
    var frequency: Frequency = .two
    var experience: Experience = .new
    var equipment: Equipment = .gym
}

/// Picks a built-in plan from the answers (issue #68, 7.4). Ids are the stable built-in slugs.
enum ProgramSuggestion {
    static let fullBody = "ganzkoerper-einsteiger-3"
    static let fullBody2 = "ganzkoerper-einsteiger-2"
    static let fullBody1 = "ganzkoerper-einsteiger-1"
    static let dumbbells = "kurzhantel-ganzkoerper-3"
    static let dumbbells2 = "kurzhantel-ganzkoerper-2"
    static let dumbbells1 = "kurzhantel-ganzkoerper-1"
    static let upperLower = "oberkoerper-unterkoerper-4"
    static let pushPullLegs3 = "push-pull-beine-3"
    static let pushPullLegs6 = "push-pull-beine-6"
    static let home1 = "zuhause-ganzkoerper-1"
    static let home2 = "zuhause-ganzkoerper-2"
    static let home3 = "zuhause-ganzkoerper-3"

    static func bestID(_ answers: ProgramAnswers) -> String {
        switch (answers.equipment, answers.experience, answers.frequency) {
        case (.home, _, .one): home1
        case (.home, _, .two): home2
        case (.home, _, _): home3
        case (.dumbbells, _, .one): dumbbells1
        case (.dumbbells, _, .two): dumbbells2
        case (.dumbbells, _, _): dumbbells
        case (.gym, _, .one): fullBody1
        case (.gym, _, .two): fullBody2
        case (.gym, .new, _): fullBody
        case (.gym, .underAYear, .three): fullBody
        case (.gym, .underAYear, _): upperLower
        case (.gym, .overAYear, .three): pushPullLegs3
        case (.gym, .overAYear, .four): upperLower
        case (.gym, .overAYear, .fiveToSix): pushPullLegs6
        }
    }

    /// The suggestion and the other built-in plans in list order. A suggestion missing from the
    /// list (an older server) falls back to the first built-in plan.
    static func pick(_ answers: ProgramAnswers, programs: [Program]) -> (best: Program, others: [Program])? {
        let builtin = programs.filter(\.builtin)
        guard let best = builtin.first(where: { $0.id == bestID(answers) }) ?? builtin.first else { return nil }
        return (best, builtin.filter { $0.id != best.id })
    }
}
