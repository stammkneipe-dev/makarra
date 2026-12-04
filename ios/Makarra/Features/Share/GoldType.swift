import SwiftUI
import UIKit

/// How a Gold layer draws: colours for the image, white glyphs only for the video's sheen mask.
enum GoldInk: Equatable {
    case gold
    case mask
}

/// The Gold colours. Quiet and warm: gold is an accent, the shadow is dark bronze, never grey.
enum GoldPalette {
    static let pale = Color(red: 0.97, green: 0.89, blue: 0.66)
    static let gold = Color(red: 0.87, green: 0.72, blue: 0.43)
    static let satin = Color(red: 0.80, green: 0.64, blue: 0.36)
    static let deep = Color(red: 0.83, green: 0.63, blue: 0.27)
    static let shadow = Color(red: 0.12, green: 0.07, blue: 0.02)
    static let highlight = Color(red: 1.0, green: 0.98, blue: 0.92)

    /// A low-contrast sweep over the cap height, like brushed metal under soft light.
    static let brushed: [(Color, CGFloat)] = [(pale, 0), (gold, 0.45), (satin, 0.62), (gold, 0.8), (pale, 1)]
    /// Barely any change: gold that reads as one colour with a light top.
    static let flat: [(Color, CGFloat)] = [(pale, 0), (gold, 0.7), (gold, 1)]
    /// The same calm sweep, a step deeper and warmer.
    static let rich: [(Color, CGFloat)] = [
        (Color(red: 0.93, green: 0.78, blue: 0.46), 0), (deep, 0.7), (Color(red: 0.78, green: 0.57, blue: 0.22), 1),
    ]
}

/// What fills a Gold line.
enum GoldFill: Equatable {
    case brushed
    case flat
    /// Darker and more saturated than `flat`, so gold holds on bright photos.
    case rich
    case white(opacity: Double)
}

/// Where Gold's letters come from.
enum GoldFont: Equatable, Sendable {
    /// The Gold pack's variable font by PostScript name, set through its `wght` axis; nil, before
    /// or without a pack, draws a system serif.
    case pack(String?)
    /// Helvetica Neue, which ships with iOS; no pack needed.
    case helveticaNeue

    /// The font the app ships, given the pack font if one is loaded.
    static func shipped(pack: String?) -> GoldFont { .pack(pack) }
}

/// One Gold font at one size and weight. Knows where the caps sit in the line box, so a gradient
/// spans the letters, not the box.
struct GoldType {
    enum Weight: Double {
        case light = 300
        case regular = 400
        case medium = 500
        case semibold = 600
    }

    let size: CGFloat
    let font: Font
    /// Cap top and baseline as shares of the line height, measured from the top.
    let capTop: CGFloat
    let baseline: CGFloat

    init(_ font: GoldFont, size: CGFloat, weight: Weight) {
        switch font {
        case .pack(let name): self.init(uiFont: Self.uiFont(name, size: size, weight: weight))
        case .helveticaNeue: self.init(uiFont: UIFont(name: Self.helveticaNeue(weight), size: size) ?? .systemFont(ofSize: size, weight: Self.systemWeight(weight)))
        }
    }

    /// The system sans, for layouts that keep the pack font out of the text.
    init(sans size: CGFloat, weight: Weight) {
        self.init(uiFont: UIFont.systemFont(ofSize: size, weight: Self.systemWeight(weight)))
    }

    private init(uiFont: UIFont) {
        let size = uiFont.pointSize
        let line = uiFont.ascender - uiFont.descender
        self.size = size
        font = Font(uiFont as CTFont)
        capTop = (uiFont.ascender - uiFont.capHeight) / line
        baseline = uiFont.ascender / line
    }

    /// `stops` squeezed between cap top and baseline; above and below it holds the end colours.
    func gradient(_ stops: [(Color, CGFloat)]) -> LinearGradient {
        LinearGradient(
            stops: stops.map { .init(color: $0.0, location: capTop + $0.1 * (baseline - capTop)) },
            startPoint: .top,
            endPoint: .bottom
        )
    }

    /// 'wght' as an OpenType tag.
    private static let weightAxis = 0x7767_6874

    private static func uiFont(_ name: String?, size: CGFloat, weight: Weight) -> UIFont {
        guard let name else {
            let system = UIFont.systemFont(ofSize: size, weight: Self.systemWeight(weight))
            return UIFont(descriptor: system.fontDescriptor.withDesign(.serif) ?? system.fontDescriptor, size: size)
        }
        let variation = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
        let descriptor = UIFontDescriptor(fontAttributes: [.name: name, variation: [weightAxis: weight.rawValue]])
        return UIFont(descriptor: descriptor, size: size)
    }

    /// The PostScript name of the Helvetica Neue cut nearest to `weight`.
    private static func helveticaNeue(_ weight: Weight) -> String {
        switch weight {
        case .light: "HelveticaNeue-Light"
        case .regular: "HelveticaNeue"
        case .medium, .semibold: "HelveticaNeue-Medium"
        }
    }

    private static func systemWeight(_ weight: Weight) -> UIFont.Weight {
        switch weight {
        case .light: .light
        case .regular: .regular
        case .medium: .medium
        case .semibold: .semibold
        }
    }
}

/// One line of Gold text. No outline, no bevel: the fill and, on the image, one faint warm shadow
/// that only keeps the letters apart from a bright photo.
struct GoldText: View {
    let text: String
    let type: GoldType
    let fill: GoldFill
    let ink: GoldInk
    var tracking: CGFloat = 0
    /// Adds a wide, very soft dark shadow, for lines that must hold on bright photos.
    var lifted = false

    var body: some View {
        switch ink {
        case .mask:
            glyphs.foregroundStyle(.white)
        case .gold:
            glyphs
                .foregroundStyle(style)
                .shadow(color: GoldPalette.shadow.opacity(0.4), radius: max(2, type.size * 0.06), x: 0, y: 1)
                .shadow(color: GoldPalette.shadow.opacity(lifted ? 0.28 : 0), radius: max(10, type.size * 0.3), x: 0, y: 2)
        }
    }

    private var glyphs: some View {
        Text(text)
            .font(type.font)
            .tracking(tracking)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            // Tracking also follows the last letter; without this, centring and gaps drift right.
            .padding(.trailing, -tracking)
    }

    private var style: AnyShapeStyle {
        switch fill {
        case .brushed: AnyShapeStyle(type.gradient(GoldPalette.brushed))
        case .flat: AnyShapeStyle(type.gradient(GoldPalette.flat))
        case .rich: AnyShapeStyle(type.gradient(GoldPalette.rich))
        case .white(let opacity): AnyShapeStyle(Color.white.opacity(opacity))
        }
    }
}

/// A 1 px gold line, the only drawn detail Gold uses.
struct GoldHairline: View {
    let ink: GoldInk
    let width: CGFloat?
    var height: CGFloat = 1

    var body: some View {
        Rectangle()
            .fill(ink == .mask ? AnyShapeStyle(Color.white) : AnyShapeStyle(GoldPalette.deep))
            .frame(width: width, height: height)
            .shadow(color: ink == .gold ? GoldPalette.shadow.opacity(0.35) : .clear, radius: 2, x: 0, y: 1)
    }
}
