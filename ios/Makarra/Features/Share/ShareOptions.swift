import CoreGraphics
import UIKit

/// The stats overlays, in swipe order. Styles without data are left out, see `available`.
enum ShareStyle: String, CaseIterable, Identifiable, Sendable {
    case minimal
    case exercises
    case record
    case week

    var id: Self { self }

    var title: String {
        switch self {
        case .minimal: "Minimal"
        case .exercises: "Übungen"
        case .record: "Bestleistung"
        case .week: "Woche"
        }
    }

    /// Minimal always works; a style without data is hidden instead of showing "Kein neuer Rekord".
    static func available(_ stats: WorkoutShareStats) -> [ShareStyle] {
        allCases.filter { style in
            switch style {
            case .minimal: true
            case .exercises: !stats.top.isEmpty
            case .record: !stats.records.isEmpty
            case .week: stats.week != nil
            }
        }
    }
}

/// The exported image size in pixels; the image is rendered at scale 1.
enum ShareFormat: String, CaseIterable, Identifiable, Sendable {
    case story
    case feed

    var id: Self { self }

    var size: CGSize {
        switch self {
        case .story: CGSize(width: 1080, height: 1920)
        case .feed: CGSize(width: 1080, height: 1350)
        }
    }

    var title: String {
        switch self {
        case .story: "Story 9:16"
        case .feed: "Feed 4:5"
        }
    }
}

/// The colour of the overlay text.
enum OverlayTint: String, CaseIterable, Identifiable, Sendable {
    case white
    case black

    var id: Self { self }

    var title: String {
        switch self {
        case .white: "Weiß"
        case .black: "Schwarz"
        }
    }

    /// The flat plate in the same colour, the default mark.
    var flatMark: LockupMark {
        switch self {
        case .white: .white
        case .black: .black
        }
    }
}

/// The plate in the corner lockup.
enum LockupMark: String, CaseIterable, Identifiable, Sendable {
    case white
    case black
    /// The grey textured plate cut out of the tinted app icon (asset `PlateMark`).
    case original

    var id: Self { self }

    var title: String {
        switch self {
        case .white: "Weiß"
        case .black: "Schwarz"
        case .original: "Original"
        }
    }

    /// The wordmark matches a flat plate; next to the grey plate it takes the overlay text colour.
    func wordTint(text: OverlayTint) -> OverlayTint {
        switch self {
        case .white: .white
        case .black: .black
        case .original: text
        }
    }
}

enum OverlayEdge: String, CaseIterable, Identifiable, Sendable {
    case top
    case bottom

    var id: Self { self }

    var title: String {
        switch self {
        case .top: "Oben"
        case .bottom: "Unten"
        }
    }
}

enum LockupCorner: String, CaseIterable, Identifiable, Sendable {
    case topLeading
    case topTrailing
    case bottomLeading
    case bottomTrailing

    var id: Self { self }

    var title: String {
        switch self {
        case .topLeading: "Oben links"
        case .topTrailing: "Oben rechts"
        case .bottomLeading: "Unten links"
        case .bottomTrailing: "Unten rechts"
        }
    }

    var symbol: String {
        switch self {
        case .topLeading: "arrow.up.left"
        case .topTrailing: "arrow.up.right"
        case .bottomLeading: "arrow.down.left"
        case .bottomTrailing: "arrow.down.right"
        }
    }

    var edge: OverlayEdge {
        switch self {
        case .topLeading, .topTrailing: .top
        case .bottomLeading, .bottomTrailing: .bottom
        }
    }

    var isLeading: Bool { self == .topLeading || self == .bottomLeading }

    /// The corner away from the stats: oben links under bottom stats, unten rechts under top stats.
    static func `default`(for stats: OverlayEdge) -> LockupCorner {
        switch stats {
        case .bottom: .topLeading
        case .top: .bottomTrailing
        }
    }
}

/// Everything the user picks in the editor besides the photo. The mark and corner follow the text
/// colour and stats edge until the user picks one.
struct ShareOptions: Equatable, Sendable {
    var style: ShareStyle = .minimal
    var format: ShareFormat = .story
    var tint: OverlayTint = .white
    var edge: OverlayEdge = .bottom
    var chosenMark: LockupMark?
    var chosenCorner: LockupCorner?

    var mark: LockupMark { chosenMark ?? tint.flatMark }
    var corner: LockupCorner { chosenCorner ?? .default(for: edge) }
}

/// Where the stats block and the corner lockup sit on the canvas, in export points (= pixels).
/// A lockup on the stats edge pushes the stats inward, so all four corners stay pickable and
/// the two never overlap.
struct ShareLayout: Equatable, Sendable {
    let canvas: CGSize
    let edge: OverlayEdge
    let corner: LockupCorner

    static let wordSize: CGFloat = 40
    /// Room reserved for the lockup; "Makarra" at 40 pt plus the plate needs about 215 pt.
    static let lockupWidth: CGFloat = 320
    static let gap: CGFloat = 32

    /// Keeps the lockup clear of Instagram's story chrome.
    var margin: CGFloat { (canvas.width * 0.05).rounded() }

    /// The plate is 1.4 times the cap height of the wordmark.
    static var plateSize: CGFloat { (wordFont.capHeight * 1.4).rounded() }

    static var lockupHeight: CGFloat { max(plateSize, wordFont.lineHeight.rounded(.up)) }

    static var wordFont: UIFont { UIFont.systemFont(ofSize: wordSize, weight: .bold) }

    var lockupFrame: CGRect {
        let size = CGSize(width: Self.lockupWidth, height: Self.lockupHeight)
        let x = corner.isLeading ? margin : canvas.width - margin - size.width
        let y = corner.edge == .top ? margin : canvas.height - margin - size.height
        return CGRect(origin: CGPoint(x: x, y: y), size: size)
    }

    /// The stats grow from their edge up to the middle of the canvas, never past it.
    var statsFrame: CGRect {
        let shift = corner.edge == edge ? Self.lockupHeight + Self.gap : 0
        let inset = margin + shift
        let height = canvas.height / 2 - inset
        let y = edge == .top ? inset : canvas.height - inset - height
        return CGRect(x: margin, y: y, width: canvas.width - 2 * margin, height: height)
    }
}
