import Foundation

/// The steps of the first-run Einführung, in the order Android shares (docs/android/PLAN.md).
enum FirstRunStep: Int, CaseIterable, Sendable {
    case welcome = 1, health, planChoice, frequency, profile, plan

    var title: String {
        switch self {
        case .welcome: String(localized: "Willkommen bei Makarra")
        case .health: String(localized: "Apple Health")
        case .planChoice: String(localized: "Wie willst du planen?")
        case .frequency: String(localized: "Wie oft pro Woche?")
        case .profile: String(localized: "Erfahrung und Geräte")
        case .plan: String(localized: "Dein Plan")
        }
    }

    var next: FirstRunStep? { FirstRunStep(rawValue: rawValue + 1) }
    var previous: FirstRunStep? { FirstRunStep(rawValue: rawValue - 1) }
    /// App Review 5.1.1(iv): the screen before the Health sheet has one way on, "Weiter".
    var isSkippable: Bool { self != .health }
}

extension ProgramAnswers.Frequency {
    /// The profile's `weekly_strength_target`: the chosen count, "5–6×" as 5.
    var weeklyTarget: Int { rawValue }
}

/// What the account already did, read from the server at sign-in.
enum AccountActivity: Equatable, Sendable {
    /// No session and no Trainingsplan run, current or past.
    case fresh
    case active
    /// A request failed; nobody gets the Einführung on a guess.
    case unknown

    init(sessions: Int?, currentRun: Bool?, pastRuns: Int?) {
        guard let sessions, let currentRun, let pastRuns else {
            self = .unknown
            return
        }
        self = sessions == 0 && !currentRun && pastRuns == 0 ? .fresh : .active
    }
}

enum FirstRunRule {
    /// Shown once per account, and only to an account that has not trained yet, so people who
    /// update the app never see it.
    static func shouldShow(seen: Bool, activity: AccountActivity) -> Bool {
        !seen && activity == .fresh
    }
}

/// "Seen" per account on this device. The key is the server's user id, not the token, so a new
/// sign-in to the same account does not show it again.
struct FirstRunSeenStore {
    let defaults: UserDefaults

    static func key(userID: String) -> String { "firstRun.seen.\(userID)" }

    func isSeen(userID: String) -> Bool {
        defaults.bool(forKey: Self.key(userID: userID))
    }

    func markSeen(userID: String) {
        defaults.set(true, forKey: Self.key(userID: userID))
    }
}
