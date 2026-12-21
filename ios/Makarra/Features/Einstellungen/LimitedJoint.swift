import SwiftUI

/// A joint or body area a profile can mark as limited (issue #438). Raw values match the Worker's
/// `LimitedJoint`; declaration order is the API's display order.
enum LimitedJoint: String, CaseIterable, Identifiable, Sendable {
    case knee
    case shoulder
    case lowerBack = "lower_back"
    case hip
    case ankle
    case wrist
    case elbow
    case neck

    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .knee: "Knie"
        case .shoulder: "Schulter"
        case .lowerBack: "Unterer Rücken"
        case .hip: "Hüfte"
        case .ankle: "Sprunggelenk"
        case .wrist: "Handgelenk"
        case .elbow: "Ellbogen"
        case .neck: "Nacken"
        }
    }
}
