import SwiftUI

/// The Gold style (ADR-018): the featured exercise, its best set and the date, with gold as an accent, laid
/// out by `GoldStyle`, with a thin, faint sheen. The font comes from the Gold pack; without
/// one, a system serif.
struct GoldOverlay: View {
    enum Mode: Equatable {
        /// Gold with the sheen at `phase` (0 before the text, 1 past it); nil draws no sheen.
        case gold(sheen: Double?)
        /// White text only, for the video's sheen mask.
        case mask
    }

    let stats: WorkoutShareStats
    let exercise: String?
    let fontName: String?
    let mode: Mode
    var edge = OverlayEdge.bottom
    var style = GoldStyle.current

    var body: some View {
        switch mode {
        case .mask:
            layout(.mask)
        case .gold(let sheen):
            layout(.gold)
                .overlay {
                    if let sheen {
                        GeometryReader { proxy in
                            GoldSheenBand(phase: sheen, size: proxy.size)
                        }
                        .mask { layout(.mask) }
                    }
                }
        }
    }

    /// The layout in its frame, kept clear of the story chrome: about 250 px from the edge on a story.
    private func layout(_ ink: GoldInk) -> some View {
        let lines = GoldLines(stats: stats, exercise: exercise)
        return GeometryReader { proxy in
            Group {
                switch style {
                case .line: GoldLine(lines: lines, font: fontName, ink: ink)
                case .hairline: GoldHairlineLayout(lines: lines, font: fontName, ink: ink)
                case .signature: GoldSignature(lines: lines, ink: ink)
                }
            }
            .padding(edge == .top ? .top : .bottom, proxy.size.height * GoldSheen.edgeClearance)
            .frame(width: proxy.size.width, height: proxy.size.height, alignment: Alignment(horizontal: style.alignment, vertical: edge == .top ? .top : .bottom))
        }
    }

    /// Brushed gold over the whole box, for the lock badge and other small gold accents.
    static let gradient = LinearGradient(
        stops: GoldPalette.brushed.map { .init(color: $0.0, location: $0.1) },
        startPoint: .top,
        endPoint: .bottom
    )
}

/// A narrow slanted streak across the frame; the caller masks it to the glyphs.
private struct GoldSheenBand: View {
    let phase: Double
    let size: CGSize

    var body: some View {
        let axis = GoldSheen.axis(phase: phase, frame: CGRect(origin: .zero, size: size))
        LinearGradient(
            stops: zip(GoldSheen.alphas, GoldSheen.locations).map { .init(color: GoldPalette.highlight.opacity($0), location: $1) },
            startPoint: UnitPoint(x: axis.start.x / size.width, y: axis.start.y / size.height),
            endPoint: UnitPoint(x: axis.end.x / size.width, y: axis.end.y / size.height)
        )
        .allowsHitTesting(false)
    }
}

/// Where the sheen is: the still image freezes it, the video sweeps it twice in 8 s.
enum GoldSheen {
    static let stillPhase = 0.45
    /// The streak's width across its axis, as a share of the frame width.
    static let bandRatio = 0.05
    static let slantDegrees = 16.0
    /// One slow sweep takes `sweep` seconds, then the text rests until the next `period` starts.
    static let sweep = 3.2
    static let period = 4.0
    /// Space between the layout and its frame edge, as a share of the frame height.
    static let edgeClearance: CGFloat = 0.2

    /// Opacity across the streak: faint, so it reads as light passing, not a flash.
    static let alphas: [Double] = [0, 0.12, 0.4, 0.12, 0]
    static let locations: [CGFloat] = [0, 0.3, 0.5, 0.7, 1]

    /// The streak centre's x on the frame's horizontal middle: fully left of the frame at 0, right of it at 1.
    static func centerX(phase: Double, frame: CGRect) -> CGFloat {
        let band = frame.width * bandRatio
        let lean = frame.height / 2 * tan(slantDegrees * .pi / 180)
        let start = frame.minX - band - lean
        return start + CGFloat(phase) * (frame.width + 2 * (band + lean))
    }

    /// The streak centre's x at height `y`; it leans right towards the top.
    static func centerX(phase: Double, frame: CGRect, at y: CGFloat) -> CGFloat {
        centerX(phase: phase, frame: frame) + (frame.midY - y) * tan(slantDegrees * .pi / 180)
    }

    /// The gradient axis, perpendicular to the streak, in the frame's top-left coordinates.
    static func axis(phase: Double, frame: CGRect) -> (start: CGPoint, end: CGPoint) {
        let angle = slantDegrees * .pi / 180
        let half = frame.width * bandRatio / 2
        let center = CGPoint(x: centerX(phase: phase, frame: frame), y: frame.midY)
        let dx = cos(angle) * half
        let dy = sin(angle) * half
        return (CGPoint(x: center.x - dx, y: center.y - dy), CGPoint(x: center.x + dx, y: center.y + dy))
    }

    /// The sheen phase at `seconds` into the video; nil while it rests off the text.
    static func phase(at seconds: Double) -> Double? {
        let local = seconds.truncatingRemainder(dividingBy: period)
        return local < sweep ? local / sweep : nil
    }
}
