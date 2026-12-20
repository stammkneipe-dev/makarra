import Foundation

/// The four equal destinations at the bottom. The profile is not a tab: it opens from the
/// top-right corner of the main pages.
enum AppTab: String, CaseIterable, Identifiable, Sendable {
    case heute
    case plan
    case coach
    case fortschritt

    var id: Self { self }

    var title: String {
        switch self {
        case .heute: String(localized: "Heute")
        case .plan: String(localized: "Plan")
        case .coach: String(localized: "Coach")
        case .fortschritt: String(localized: "Fortschritt")
        }
    }

    /// The tab bar fills the symbol itself when the tab is selected.
    var symbol: String {
        switch self {
        case .heute: "dumbbell"
        case .plan: "calendar"
        case .coach: "bubble.left.and.bubble.right"
        case .fortschritt: "chart.line.uptrend.xyaxis"
        }
    }

    /// The tab that shows the live training.
    static let training = AppTab.heute

    /// The workout accessory shows on every tab while a workout runs, except on the one that
    /// already shows the live training with its own bar.
    func showsWorkoutAccessory(workoutRunning: Bool) -> Bool {
        workoutRunning && self != Self.training
    }
}

/// The native sub-picker of the Fortschritt tab.
enum ProgressSection: String, CaseIterable, Identifiable, Sendable {
    case overview
    case history
    case body

    var id: Self { self }

    var title: String {
        switch self {
        case .overview: String(localized: "Übersicht")
        case .history: String(localized: "Verlauf")
        case .body: String(localized: "Körper")
        }
    }
}

/// Where a link, widget, shortcut, reminder or old tab name lands after the rework.
enum AppDestination: Equatable, Sendable {
    case heute
    case plan
    case coach
    case progress(ProgressSection)
    case profile
    case settings

    /// The tab to select, or nil when the destination opens the profile instead.
    var tab: AppTab? {
        switch self {
        case .heute: .heute
        case .plan: .plan
        case .coach: .coach
        case .progress: .fortschritt
        case .profile, .settings: nil
        }
    }

    var progressSection: ProgressSection? {
        if case .progress(let section) = self { return section }
        return nil
    }

    var opensProfile: Bool {
        self == .profile || self == .settings
    }
}

/// The tab names that older links, widgets and saved state may still carry. Each maps to its
/// new home, so nothing that pointed at a tab goes dead.
enum LegacyTab: String, CaseIterable, Sendable {
    case kraft
    case tracking
    case verlauf
    case einstellungen

    var destination: AppDestination {
        switch self {
        case .kraft: .heute
        case .tracking: .progress(.body)
        case .verlauf: .progress(.history)
        case .einstellungen: .settings
        }
    }
}
