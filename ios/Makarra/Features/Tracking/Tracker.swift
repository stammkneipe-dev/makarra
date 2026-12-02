import SwiftUI

/// One page of the Tracking tab. A new tracker is one case here plus its page in `TrackerPage`.
/// The raw values are kept in scene storage and in intents, so they never change.
enum Tracker: String, CaseIterable, Identifiable, Sendable {
    case weight
    case bike

    var id: Self { self }

    /// The segment title in the picker.
    var title: String {
        switch self {
        case .weight: "Gewicht"
        case .bike: "Rad"
        }
    }

    var symbol: String {
        switch self {
        case .weight: "scalemass"
        case .bike: "bicycle"
        }
    }

    var tint: Color {
        switch self {
        case .weight: .stahl
        case .bike: .rad
        }
    }

    /// The fill of a prominent button with white text. `rad` is a text colour in dark mode and
    /// too light for white on top, so Rad has its own fill token; docs/ios/design-tokens.md.
    var fill: Color {
        switch self {
        case .weight: .stahl
        case .bike: .radFill
        }
    }

    /// The name of the add action, in the toolbar menu and the empty state.
    var addLabel: String {
        switch self {
        case .weight: "Wiegen"
        case .bike: "Neue Fahrt"
        }
    }

    /// The page shown when nothing is stored yet.
    static let initial = Tracker.weight

    /// The add menu: `current` first, then the rest in picker order.
    static func addOrder(current: Tracker) -> [Tracker] {
        [current] + allCases.filter { $0 != current }
    }
}
