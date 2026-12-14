import CoreGraphics
import UIKit

/// The stats overlays, in swipe order. Styles without data are left out, see `available`.
enum ShareStyle: String, CaseIterable, Identifiable, Sendable {
    case minimal
    case exercises
    case record
    case week
    /// Plus and up (ADR-018); without a verified proof the editor does not list it at all.
    case gold

    var id: Self { self }

    var title: String {
        switch self {
        case .minimal: String(localized: "Minimal")
        case .exercises: String(localized: "Übungen")
        case .record: String(localized: "Bestleistung")
        case .week: String(localized: "Woche")
        case .gold: String(localized: "Gold")
        }
    }

    /// Minimal always works; a style without data is hidden instead of showing "Kein neuer Rekord".
    /// Gold is listed only with a verified proof: App Review rejects locked features that can't be
    /// bought, so there is no lock, no blurred preview and no "Kommt bald".
    static func available(_ stats: WorkoutShareStats, goldUnlocked: Bool) -> [ShareStyle] {
        allCases.filter { style in
            switch style {
            case .minimal: true
            case .exercises: !stats.top.isEmpty
            case .record: !stats.records.isEmpty
            case .week: stats.week != nil
            case .gold: goldUnlocked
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
        case .story: String(localized: "Story 9:16")
        case .feed: String(localized: "Feed 4:5")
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
        case .white: String(localized: "Weiß")
        case .black: String(localized: "Schwarz")
        }
    }
}

enum OverlayEdge: String, CaseIterable, Identifiable, Sendable {
    case top
    case bottom

    var id: Self { self }

    var title: String {
        switch self {
        case .top: String(localized: "Oben")
        case .bottom: String(localized: "Unten")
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
        case .topLeading: String(localized: "Oben links")
        case .topTrailing: String(localized: "Oben rechts")
        case .bottomLeading: String(localized: "Unten links")
        case .bottomTrailing: String(localized: "Unten rechts")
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

/// Everything the user picks in the editor besides the photo. The corner follows the stats edge
/// and Minimal's exercise is the one with the most volume until the user picks one.
struct ShareOptions: Equatable, Sendable {
    var style: ShareStyle = .minimal
    var format: ShareFormat = .story
    var tint: OverlayTint = .white
    var edge: OverlayEdge = .bottom
    var chosenCorner: LockupCorner?
    /// `WorkoutExercise.id` of the exercise Minimal shows.
    var chosenExercise: String?

    var corner: LockupCorner { chosenCorner ?? .default(for: edge) }
}

/// Instagram story chrome (#294): the share of the canvas the story header, caption field and
/// reply bar cover. Text and the lockup stay inside this rect on every variant and format; the
/// photo stays full-bleed. Top is about 250 px at 1080x1920, bottom a little more.
enum ShareSafeZone {
    static let topFraction: CGFloat = 0.13
    static let bottomFraction: CGFloat = 0.18
    static let sideFraction: CGFloat = 0.05

    static func rect(in canvas: CGSize) -> CGRect {
        let side = (canvas.width * sideFraction).rounded()
        let top = (canvas.height * topFraction).rounded()
        let bottom = (canvas.height * bottomFraction).rounded()
        return CGRect(
            x: side, y: top,
            width: canvas.width - 2 * side,
            height: canvas.height - top - bottom
        )
    }
}

/// Where the stats block and the corner lockup sit on the canvas, in export points (= pixels).
/// Both frames lie inside `ShareSafeZone`; a lockup on the stats edge pushes the stats inward,
/// so all four corners stay pickable and the two never overlap.
struct ShareLayout: Equatable, Sendable {
    let canvas: CGSize
    let edge: OverlayEdge
    let corner: LockupCorner

    static let wordSize: CGFloat = 40
    /// Room reserved for the lockup; "Makarra" at 40 pt plus the plate needs about 215 pt.
    static let lockupWidth: CGFloat = 320
    static let gap: CGFloat = 32

    var safeRect: CGRect { ShareSafeZone.rect(in: canvas) }

    /// The grey plate is 1.6 times the cap height of the wordmark; smaller, its texture and inner
    /// ring blur away.
    static var plateSize: CGFloat { (wordFont.capHeight * 1.6).rounded() }

    static var lockupHeight: CGFloat { max(plateSize, wordFont.lineHeight.rounded(.up)) }

    static var wordFont: UIFont { UIFont.systemFont(ofSize: wordSize, weight: .bold) }

    var lockupFrame: CGRect {
        let size = CGSize(width: Self.lockupWidth, height: Self.lockupHeight)
        let x = corner.isLeading ? safeRect.minX : safeRect.maxX - size.width
        let y = corner.edge == .top ? safeRect.minY : safeRect.maxY - size.height
        return CGRect(origin: CGPoint(x: x, y: y), size: size)
    }

    /// The stats grow from their edge, at most half the canvas tall, inside the safe rect.
    var statsFrame: CGRect {
        let shift = corner.edge == edge ? Self.lockupHeight + Self.gap : 0
        let height = min(safeRect.height - shift, (canvas.height / 2).rounded())
        let y = edge == .top ? safeRect.minY + shift : safeRect.maxY - shift - height
        return CGRect(x: safeRect.minX, y: y, width: safeRect.width, height: max(0, height))
    }
}
