import Foundation

/// The three onboarding answers. Not stored.
struct ProgramAnswers: Equatable, Sendable {
    enum Frequency: Int, CaseIterable, Identifiable, Sendable {
        case two = 2, three = 3, four = 4, fiveToSix = 5

        var id: Int { rawValue }

        var label: String {
            switch self {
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
        case gym, dumbbells

        var id: Self { self }

        var label: String {
            switch self {
            case .gym: String(localized: "Studio")
            case .dumbbells: String(localized: "Nur Kurzhanteln")
            }
        }
    }

    var frequency: Frequency = .three
    var experience: Experience = .new
    var equipment: Equipment = .gym
}

/// Picks a built-in plan from the answers (issue #68, 7.4). Ids are the stable built-in slugs.
enum ProgramSuggestion {
    static let fullBody = "ganzkoerper-einsteiger-3"
    static let dumbbells = "kurzhantel-ganzkoerper-3"
    static let upperLower = "oberkoerper-unterkoerper-4"
    static let pushPullLegs3 = "push-pull-beine-3"
    static let pushPullLegs6 = "push-pull-beine-6"

    static func bestID(_ answers: ProgramAnswers) -> String {
        switch (answers.equipment, answers.experience, answers.frequency) {
        case (.dumbbells, _, _): dumbbells
        case (.gym, .new, _), (.gym, _, .two): fullBody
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
