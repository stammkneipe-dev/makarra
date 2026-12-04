import SwiftUI

/// The Gold style (ADR-018): the featured exercise, its best set and the date in a gold gradient,
/// with a glossy band and a soft shadow. The font comes from the Gold pack; without one, a system serif.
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

    var body: some View {
        switch mode {
        case .mask:
            lines.foregroundStyle(.white)
        case .gold(let sheen):
            lines
                .foregroundStyle(Self.gradient)
                .overlay {
                    if let sheen {
                        SheenBand(phase: sheen)
                            .mask { lines.foregroundStyle(.white) }
                    }
                }
                .shadow(color: .black.opacity(0.35), radius: 12, x: 0, y: 6)
        }
    }

    private var lines: some View {
        let featured = stats.featured(exercise)
        return VStack(alignment: .leading, spacing: 10) {
            Text(featured?.name ?? "Training")
                .font(font(size: 104, weight: .bold))
            if let featured {
                Text(ShareStats.set(featured.best))
                    .font(font(size: 76, weight: .semibold))
                    .monospacedDigit()
            }
            Text(ShareStats.date(stats.date))
                .font(font(size: 36, weight: .medium))
        }
        .lineLimit(1)
        .minimumScaleFactor(0.5)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
    }

    private func font(size: CGFloat, weight: Font.Weight) -> Font {
        if let fontName { return .custom(fontName, fixedSize: size) }
        return .system(size: size, weight: weight, design: .serif)
    }

    static let gradient = LinearGradient(
        stops: [
            .init(color: Color(red: 0.99, green: 0.93, blue: 0.68), location: 0),
            .init(color: Color(red: 0.88, green: 0.71, blue: 0.30), location: 0.35),
            .init(color: Color(red: 0.72, green: 0.53, blue: 0.17), location: 0.6),
            .init(color: Color(red: 0.95, green: 0.82, blue: 0.48), location: 0.8),
            .init(color: Color(red: 0.61, green: 0.42, blue: 0.12), location: 1),
        ],
        startPoint: .top,
        endPoint: .bottom
    )
}

/// A slanted white band that runs from left of the text (phase 0) to right of it (phase 1).
private struct SheenBand: View {
    let phase: Double

    var body: some View {
        GeometryReader { proxy in
            let band = proxy.size.width * GoldSheen.bandRatio
            LinearGradient(
                stops: [
                    .init(color: .white.opacity(0), location: 0),
                    .init(color: .white.opacity(0.75), location: 0.5),
                    .init(color: .white.opacity(0), location: 1),
                ],
                startPoint: .leading,
                endPoint: .trailing
            )
            .frame(width: band, height: proxy.size.height * 1.6)
            .rotationEffect(.degrees(GoldSheen.slantDegrees))
            .offset(x: GoldSheen.bandX(phase: phase, width: proxy.size.width), y: -proxy.size.height * 0.3)
        }
        .allowsHitTesting(false)
    }
}

/// Where the sheen is: the still image freezes it, the video sweeps it twice in 8 s.
enum GoldSheen {
    static let stillPhase = 0.38
    static let bandRatio = 0.28
    static let slantDegrees = 18.0
    /// One sweep takes `sweep` seconds, then the text rests until the next `period` starts.
    static let sweep = 2.4
    static let period = 4.0

    /// The band's leading x: fully left of the text at 0, fully right of it at 1.
    static func bandX(phase: Double, width: CGFloat) -> CGFloat {
        let band = width * bandRatio
        return -band + CGFloat(phase) * (width + band)
    }

    /// The sheen phase at `seconds` into the video; nil while it rests off the text.
    static func phase(at seconds: Double) -> Double? {
        let local = seconds.truncatingRemainder(dividingBy: period)
        return local < sweep ? local / sweep : nil
    }
}
