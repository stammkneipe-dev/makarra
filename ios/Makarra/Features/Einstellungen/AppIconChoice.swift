import SwiftUI

/// The app icons offered in Einstellungen → App-Icon. Each alternate is its own `.appiconset`,
/// listed in `ASSETCATALOG_COMPILER_ALTERNATE_APPICON_NAMES` in project.yml; MakarraTests ties the two together.
enum AppIconChoice: String, CaseIterable, Identifiable, Sendable {
    /// The primary `AppIcon`: light, dark and tinted, following the Home Screen style.
    case automatic
    case paper
    case graphite
    case orange

    var id: Self { self }

    /// The name for `UIApplication.setAlternateIconName(_:)`; `nil` is the primary icon.
    var alternateIconName: String? {
        switch self {
        case .automatic: nil
        case .paper: "AppIconPaper"
        case .graphite: "AppIconGraphite"
        case .orange: "AppIconOrange"
        }
    }

    /// Reads `UIApplication.alternateIconName`. A name this build does not ship counts as the primary icon.
    init(alternateIconName: String?) {
        self = Self.allCases.first { $0.alternateIconName == alternateIconName } ?? .automatic
    }

    var title: String {
        switch self {
        case .automatic: String(localized: "Automatisch")
        case .paper: String(localized: "Papier")
        case .graphite: String(localized: "Graphit")
        case .orange: String(localized: "Orange")
        }
    }

    var detail: String? {
        switch self {
        case .automatic: String(localized: "Folgt dem Stil deines Home-Bildschirms (hell, dunkel, getönt).")
        case .paper, .graphite, .orange: nil
        }
    }

    /// App icon sets cannot be loaded as images, so each choice has a small copy as a regular image asset.
    var preview: ImageResource {
        switch self {
        case .automatic: .iconPreviewAutomatic
        case .paper: .iconPreviewPaper
        case .graphite: .iconPreviewGraphite
        case .orange: .iconPreviewOrange
        }
    }
}
