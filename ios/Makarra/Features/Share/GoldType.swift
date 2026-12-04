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
    static let deep = Color(red: 0.83, green: 0.63, blue: 0.27)
    static let shadow = Color(red: 0.12, green: 0.07, blue: 0.02)

    /// A calm sweep over the cap height, deep and saturated enough to hold on bright photos.
    static let rich: [(Color, CGFloat)] = [
        (Color(red: 0.93, green: 0.78, blue: 0.46), 0), (deep, 0.7), (Color(red: 0.78, green: 0.57, blue: 0.22), 1),
    ]
}

/// What fills a Gold line.
enum GoldFill: Equatable {
    case rich
    case white(opacity: Double)
}

/// Where Gold's letters come from.
enum GoldFont: Equatable, Sendable {
    /// The Gold pack's variable font (Inter Tight) by its registered PostScript name, set through
    /// its `wght` axis.
    case pack(String)
    /// Helvetica Neue, which ships with iOS: Gold before or without a pack.
    case helveticaNeue

    init(pack name: String?) {
        self = name.map(GoldFont.pack) ?? .helveticaNeue
    }
}

/// One Gold font at one size and weight. Knows where the caps sit in the line box, so a gradient
/// spans the letters, not the box.
struct GoldType {
    enum Weight: Double {
        case light = 300
        case medium = 500
    }

    let size: CGFloat
    let font: Font
    /// Cap top and baseline as shares of the line height, measured from the top.
    let capTop: CGFloat
    let baseline: CGFloat

    init(_ font: GoldFont, size: CGFloat, weight: Weight) {
        let uiFont = Self.uiFont(font, size: size, weight: weight)
        let line = uiFont.ascender - uiFont.descender
        self.size = size
        self.font = Font(uiFont as CTFont)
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
    static let weightAxis = 0x7767_6874

    /// Any named instance of the variable font, moved to `weight` on its `wght` axis.
    static func packDescriptor(_ name: String, weight: Weight) -> UIFontDescriptor {
        let variation = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
        return UIFontDescriptor(fontAttributes: [.name: name, variation: [weightAxis: weight.rawValue]])
    }

    /// The pack font at `weight` on its `wght` axis, or the Helvetica Neue cut nearest to it.
    static func uiFont(_ font: GoldFont, size: CGFloat, weight: Weight) -> UIFont {
        switch font {
        case .pack(let name):
            return UIFont(descriptor: packDescriptor(name, weight: weight), size: size)
        case .helveticaNeue:
            let name = weight == .light ? "HelveticaNeue-Light" : "HelveticaNeue-Medium"
            return UIFont(name: name, size: size) ?? .systemFont(ofSize: size, weight: weight == .light ? .light : .medium)
        }
    }
}

/// One line of Gold text. No outline, no bevel: the fill and, on the image, a faint warm shadow
/// plus a wide, very soft one that keeps the letters apart from a bright photo.
struct GoldText: View {
    let text: String
    let type: GoldType
    let fill: GoldFill
    let ink: GoldInk
    var tracking: CGFloat = 0

    var body: some View {
        switch ink {
        case .mask:
            glyphs.foregroundStyle(.white)
        case .gold:
            glyphs
                .foregroundStyle(style)
                .shadow(color: GoldPalette.shadow.opacity(0.4), radius: max(2, type.size * 0.06), x: 0, y: 1)
                .shadow(color: GoldPalette.shadow.opacity(0.28), radius: max(10, type.size * 0.3), x: 0, y: 2)
        }
    }

    private var glyphs: some View {
        Text(text)
            .font(type.font)
            .tracking(tracking)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            // Tracking also follows the last letter; without this, centring drifts right.
            .padding(.trailing, -tracking)
    }

    private var style: AnyShapeStyle {
        switch fill {
        case .rich: AnyShapeStyle(type.gradient(GoldPalette.rich))
        case .white(let opacity): AnyShapeStyle(Color.white.opacity(opacity))
        }
    }
}

/// A 1 px gold line, the only drawn detail Gold uses.
struct GoldHairline: View {
    let ink: GoldInk
    let width: CGFloat

    var body: some View {
        Rectangle()
            .fill(ink == .mask ? AnyShapeStyle(Color.white) : AnyShapeStyle(GoldPalette.deep))
            .frame(width: width, height: 1)
            .shadow(color: ink == .gold ? GoldPalette.shadow.opacity(0.35) : .clear, radius: 2, x: 0, y: 1)
    }
}
