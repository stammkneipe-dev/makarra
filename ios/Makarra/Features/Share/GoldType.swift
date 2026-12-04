import SwiftUI
import UIKit

/// How a Gold layer draws: metal for the image, white glyphs only for the video's sheen mask.
enum GoldInk: Equatable {
    case gold
    case mask
}

/// The Gold colours. Warm throughout: the shadow is dark bronze, never grey.
enum GoldPalette {
    static let light = Color(red: 1.0, green: 0.95, blue: 0.76)
    static let gold = Color(red: 0.93, green: 0.76, blue: 0.37)
    static let deep = Color(red: 0.55, green: 0.36, blue: 0.11)
    static let bronze = Color(red: 0.30, green: 0.17, blue: 0.04)
    static let shadow = Color(red: 0.16, green: 0.08, blue: 0.01)
    static let highlight = Color(red: 1.0, green: 0.99, blue: 0.93)

    /// One metal sweep, top to bottom of a cap: light, gold, a dark horizon in the middle, light again.
    static let metal: [(Color, CGFloat)] = [
        (light, 0), (gold, 0.3), (Color(red: 0.80, green: 0.60, blue: 0.24), 0.47), (deep, 0.5),
        (Color(red: 0.74, green: 0.54, blue: 0.20), 0.56), (gold, 0.76), (light, 1),
    ]
}

/// One Gold font at one size: the pack font at a weight of its `wght` axis, or a system serif.
/// Knows where the caps sit in the line box, so the metal gradient spans the letters, not the box.
struct GoldType {
    enum Weight: Double {
        case bold = 700
        case black = 900
    }

    let size: CGFloat
    let font: Font
    /// Cap top and baseline as shares of the line height, measured from the top.
    let capTop: CGFloat
    let baseline: CGFloat

    init(_ name: String?, size: CGFloat, weight: Weight) {
        let uiFont = Self.uiFont(name, size: size, weight: weight)
        let line = uiFont.ascender - uiFont.descender
        self.size = size
        font = Font(uiFont as CTFont)
        capTop = (uiFont.ascender - uiFont.capHeight) / line
        baseline = uiFont.ascender / line
    }

    /// The metal gradient squeezed between cap top and baseline; above and below it holds the end colours.
    var metal: LinearGradient {
        LinearGradient(
            stops: GoldPalette.metal.map { .init(color: $0.0, location: capTop + $0.1 * (baseline - capTop)) },
            startPoint: .top,
            endPoint: .bottom
        )
    }

    /// 'wght' as an OpenType tag.
    private static let weightAxis = 0x7767_6874

    private static func uiFont(_ name: String?, size: CGFloat, weight: Weight) -> UIFont {
        guard let name else {
            let system = UIFont.systemFont(ofSize: size, weight: weight == .black ? .black : .bold)
            return UIFont(descriptor: system.fontDescriptor.withDesign(.serif) ?? system.fontDescriptor, size: size)
        }
        let variation = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
        let descriptor = UIFontDescriptor(fontAttributes: [.name: name, variation: [weightAxis: weight.rawValue]])
        return UIFont(descriptor: descriptor, size: size)
    }
}

/// The bounds of the line the sparkle sits on.
struct GoldHeroKey: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil

    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) {
        value = value ?? nextValue()
    }
}

/// One line of Gold: metal fill, a light inner top edge and a darker inner bottom edge, a thin
/// bronze outline and a warm shadow. Large lines get the bevel; small ones stay crisp.
struct GoldText: View {
    let text: String
    let type: GoldType
    let ink: GoldInk
    var tracking: CGFloat = 0
    var hero = false

    var body: some View {
        switch ink {
        case .mask:
            glyphs.foregroundStyle(.white)
        case .gold:
            glyphs
                .foregroundStyle(type.metal)
                .overlay { if bevelled { edge(GoldPalette.highlight, dy: rim) } }
                .overlay { if bevelled { edge(GoldPalette.bronze.opacity(0.55), dy: -rim * 1.5) } }
                .background { outline }
                .shadow(color: GoldPalette.shadow.opacity(0.55), radius: 1.5, x: 0, y: 1.5)
                .shadow(color: GoldPalette.shadow.opacity(0.45), radius: min(type.size * 0.07, 16), x: 0, y: min(type.size * 0.035, 8))
                .anchorPreference(key: GoldHeroKey.self, value: .bounds) { hero ? $0 : nil }
        }
    }

    private var glyphs: some View {
        Text(text)
            .font(type.font)
            .tracking(tracking)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
    }

    private var bevelled: Bool { type.size >= 56 }
    private var rim: CGFloat { max(1, (type.size * 0.012).rounded()) }

    /// The strip of the glyphs that a copy shifted by `dy` does not cover: a top edge for positive `dy`.
    private func edge(_ color: Color, dy: CGFloat) -> some View {
        glyphs
            .foregroundStyle(color)
            .mask {
                ZStack {
                    glyphs.foregroundStyle(.white)
                    glyphs.foregroundStyle(.white).offset(y: dy).blendMode(.destinationOut)
                }
                .compositingGroup()
            }
    }

    /// Eight bronze copies around the fill read as a stroke; SwiftUI has no text stroke.
    private var outline: some View {
        let width = max(1, type.size * 0.012)
        return ZStack {
            ForEach(0..<8, id: \.self) { step in
                let angle = Double(step) * .pi / 4
                glyphs
                    .foregroundStyle(GoldPalette.bronze)
                    .offset(x: cos(angle) * width, y: sin(angle) * width)
            }
        }
    }
}
