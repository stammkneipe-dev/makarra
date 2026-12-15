import SwiftUI

/// One page of the Tracking tab. A new tracker is one case here plus its page in `TrackerPage`.
/// The raw values are kept in scene storage and in intents, so they never change.
enum Tracker: String, CaseIterable, Identifiable, Sendable {
    case weight
    case measurements
    case bike
    case swim

    var id: Self { self }

    /// The segment title in the picker.
    var title: String {
        switch self {
        case .weight: String(localized: "Gewicht")
        case .measurements: String(localized: "Maße")
        case .bike: String(localized: "Rad")
        case .swim: String(localized: "Schwimmen")
        }
    }

    var symbol: String {
        switch self {
        case .weight: "scalemass"
        case .measurements: "ruler"
        case .bike: "bicycle"
        case .swim: "figure.pool.swim"
        }
    }

    var tint: Color {
        switch self {
        case .weight: .stahl
        case .measurements: .stahl
        case .bike: .rad
        case .swim: .wasser
        }
    }

    /// The fill of a prominent button with white text. `rad` is a text colour in dark mode and
    /// too light for white on top, so Rad and Schwimmen have their own fill tokens; docs/ios/design-tokens.md.
    var fill: Color {
        switch self {
        case .weight: .stahl
        case .measurements: .stahl
        case .bike: .radFill
        case .swim: .wasserFill
        }
    }

    /// The name of the add action, in the toolbar menu and the empty state.
    var addLabel: String {
        switch self {
        case .weight: String(localized: "Wiegen")
        case .measurements: String(localized: "Maß eintragen")
        case .bike: String(localized: "Neue Fahrt")
        case .swim: String(localized: "Schwimmen eintragen")
        }
    }

    /// The page shown when nothing is stored yet.
    static let initial = Tracker.weight

    /// The add menu: `current` first, then the rest in picker order.
    static func addOrder(current: Tracker) -> [Tracker] {
        [current] + allCases.filter { $0 != current }
    }
}
