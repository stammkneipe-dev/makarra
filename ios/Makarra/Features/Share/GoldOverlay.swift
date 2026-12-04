import SwiftUI

/// The Gold style (ADR-018): the featured exercise, its best set and the date in metal type, laid
/// out by `GoldStyle`, with a narrow sheen and a sparkle. The font comes from the Gold pack; without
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
                .overlayPreferenceValue(GoldHeroKey.self) { hero in
                    if let sheen, let hero {
                        GeometryReader { proxy in
                            GoldSparkle(phase: sheen, size: proxy.size, hero: proxy[hero])
                        }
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
                case .medal: GoldMedal(lines: lines, font: fontName, ink: ink)
                case .plaque: GoldPlaque(lines: lines, font: fontName, ink: ink)
                case .monogram: GoldMonogram(lines: lines, font: fontName, ink: ink)
                }
            }
            .padding(edge == .top ? .top : .bottom, proxy.size.height * GoldSheen.edgeClearance)
            .frame(width: proxy.size.width, height: proxy.size.height, alignment: edge == .top ? .top : .bottom)
        }
    }

    /// The light end of the metal, for the lock badge and other small gold accents.
    static let gradient = LinearGradient(
        stops: GoldPalette.metal.map { .init(color: $0.0, location: $0.1) },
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

/// A four-pointed star where the streak crosses the top of the hero line.
private struct GoldSparkle: View {
    let phase: Double
    let size: CGSize
    let hero: CGRect

    var body: some View {
        let x = GoldSheen.centerX(phase: phase, frame: CGRect(origin: .zero, size: size), at: hero.minY + hero.height * 0.22)
        let reach = min(hero.height * 0.5, 72)
        if x > hero.minX, x < hero.maxX {
            ZStack {
                Circle()
                    .fill(RadialGradient(colors: [GoldPalette.highlight.opacity(0.7), GoldPalette.light.opacity(0)], center: .center, startRadius: 0, endRadius: reach * 0.22))
                    .frame(width: reach * 0.44, height: reach * 0.44)
                SparkleShape()
                    .fill(GoldPalette.highlight)
                    .frame(width: reach * 0.7, height: reach)
                SparkleShape()
                    .fill(GoldPalette.highlight.opacity(0.75))
                    .frame(width: reach * 0.32, height: reach * 0.32)
                    .rotationEffect(.degrees(45))
            }
            .shadow(color: GoldPalette.light.opacity(0.8), radius: 4)
            .position(x: x, y: hero.minY + hero.height * 0.22)
            .allowsHitTesting(false)
        }
    }
}

private struct SparkleShape: Shape {
    func path(in rect: CGRect) -> Path {
        let c = CGPoint(x: rect.midX, y: rect.midY)
        let pinch = min(rect.width, rect.height) * 0.03
        var path = Path()
        path.move(to: CGPoint(x: c.x, y: rect.minY))
        path.addQuadCurve(to: CGPoint(x: rect.maxX, y: c.y), control: CGPoint(x: c.x + pinch, y: c.y - pinch))
        path.addQuadCurve(to: CGPoint(x: c.x, y: rect.maxY), control: CGPoint(x: c.x + pinch, y: c.y + pinch))
        path.addQuadCurve(to: CGPoint(x: rect.minX, y: c.y), control: CGPoint(x: c.x - pinch, y: c.y + pinch))
        path.addQuadCurve(to: CGPoint(x: c.x, y: rect.minY), control: CGPoint(x: c.x - pinch, y: c.y - pinch))
        return path
    }
}

/// Where the sheen is: the still image freezes it, the video sweeps it twice in 8 s.
enum GoldSheen {
    static let stillPhase = 0.42
    /// The streak's width across its axis, as a share of the frame width.
    static let bandRatio = 0.08
    static let slantDegrees = 20.0
    /// One sweep takes `sweep` seconds, then the text rests until the next `period` starts.
    static let sweep = 2.4
    static let period = 4.0
    /// Space between the layout and its frame edge, as a share of the frame height.
    static let edgeClearance: CGFloat = 0.19

    /// Opacity across the streak: a soft rim and a sharp, bright core.
    static let alphas: [Double] = [0, 0.22, 0.7, 1, 0.7, 0.22, 0]
    static let locations: [CGFloat] = [0, 0.28, 0.45, 0.5, 0.55, 0.72, 1]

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
