import SwiftUI
import UIKit

/// Design tokens from docs/ios/design-tokens.md. Colors live in Shared/Colors.xcassets, which app
/// and widget extension both compile (light and dark per token) and are reached through the generated `Color.paper` etc.
enum Theme {
    enum Space {
        static let unit: CGFloat = 4
        static let row: CGFloat = 8
        static let cardGap: CGFloat = 12
        static let cardPad: CGFloat = 16
        static let edge: CGFloat = 20
        static let section: CGFloat = 24
    }

    enum Radius {
        static let card: CGFloat = 16
        static let control: CGFloat = 12
        static let chip: CGFloat = 8
        static let bar: CGFloat = 3
    }

    enum Size {
        static let cardStroke: CGFloat = 1
        static let planMark: CGFloat = 68
        static let ring: CGFloat = 100
        static let ringTrack: CGFloat = 10
        static let chartWeeks: CGFloat = 140
        static let chartProgress: CGFloat = 140
        static let pointMarker: CGFloat = 8
        static let pointRide: CGFloat = 4
        static let lineTrend: CGFloat = 2
        static let ridesPerWeekShown = 3
        static let trendAreaOpacity = 0.35
    }

    enum Motion {
        static let standard = Animation.spring(response: 0.35, dampingFraction: 0.85)
        static let ringFill = Animation.easeOut(duration: 0.6)
        static let barGrow = Animation.easeOut(duration: 0.4)
        static let barStagger: Double = 0.03
        static let reducedMotion = Animation.easeInOut(duration: 0.2)

        /// The set adjuster opening and closing: one spring carries the glass morph and the value's
        /// flight between chip and adjuster. With Reduce Motion a plain crossfade.
        static func adjuster(reduceMotion: Bool) -> Animation {
            reduceMotion ? reducedMotion : .spring(duration: 0.35, bounce: 0.15)
        }
    }
}

/// One typography role. Rounded roles are metrics and always use tabular digits.
struct TypeRole: Equatable, Sendable {
    let size: CGFloat
    let weight: Font.Weight
    let design: Font.Design
    let dynamicTypeBase: Font.TextStyle

    var usesTabularDigits: Bool { design == .rounded }

    static let display = TypeRole(size: 40, weight: .bold, design: .rounded, dynamicTypeBase: .largeTitle)
    static let title = TypeRole(size: 28, weight: .bold, design: .default, dynamicTypeBase: .title)
    static let sectionHead = TypeRole(size: 20, weight: .semibold, design: .default, dynamicTypeBase: .title3)
    static let metric = TypeRole(size: 28, weight: .semibold, design: .rounded, dynamicTypeBase: .title)
    static let body = TypeRole(size: 17, weight: .regular, design: .default, dynamicTypeBase: .body)
    static let callout = TypeRole(size: 16, weight: .regular, design: .default, dynamicTypeBase: .callout)
    static let subhead = TypeRole(size: 15, weight: .regular, design: .default, dynamicTypeBase: .subheadline)
    static let footnote = TypeRole(size: 13, weight: .medium, design: .default, dynamicTypeBase: .footnote)
    static let caption = TypeRole(size: 12, weight: .regular, design: .default, dynamicTypeBase: .caption)
}

private struct TypeRoleModifier: ViewModifier {
    let role: TypeRole
    @ScaledMetric private var size: CGFloat

    init(role: TypeRole) {
        self.role = role
        _size = ScaledMetric(wrappedValue: role.size, relativeTo: role.dynamicTypeBase)
    }

    func body(content: Content) -> some View {
        let font = Font.system(size: size, weight: role.weight, design: role.design)
        content.font(role.usesTabularDigits ? font.monospacedDigit() : font)
    }
}

extension View {
    func trainingAction() -> some View {
        font(.headline)
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .buttonStyle(.glassProminent)
            .buttonBorderShape(.roundedRectangle(radius: Theme.Radius.card))
            .controlSize(.large)
            .tint(Color.kraftFill)
    }

    /// Applies a typography role, scaled with Dynamic Type relative to the role's base style.
    func typeRole(_ role: TypeRole) -> some View {
        modifier(TypeRoleModifier(role: role))
    }
}

/// The app's section header style: headline ink text used in list sections.
struct SectionTitle: View {
    let title: String

    var body: some View {
        ScaledLabel(text: title, style: .headline, colorName: "ink")
    }
}

/// Native label for visible text the iOS 26 accessibility audit misreads as not scaling
/// (`Dynamic Type font sizes are partially unsupported`) in lower list cells. Keeps UIKit's
/// preferred fonts, Dynamic Type scaling and the app's ink colors.
struct ScaledLabel: UIViewRepresentable {
    let text: String
    var style: UIFont.TextStyle = .body
    var weight: UIFont.Weight?
    var colorName: String = "ink"
    var alignment: NSTextAlignment = .natural

    func makeUIView(context: Context) -> UILabel {
        let label = UILabel()
        label.numberOfLines = 0
        label.adjustsFontForContentSizeCategory = true
        label.setContentHuggingPriority(.required, for: .vertical)
        label.setContentCompressionResistancePriority(.required, for: .vertical)
        configure(label)
        return label
    }

    func updateUIView(_ label: UILabel, context: Context) { configure(label) }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView label: UILabel, context: Context) -> CGSize? {
        let width = proposal.width ?? .greatestFiniteMagnitude
        let size = label.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude))
        return CGSize(width: proposal.width ?? size.width, height: size.height)
    }

    private func configure(_ label: UILabel) {
        label.text = text
        label.textAlignment = alignment
        label.textColor = UIColor(named: colorName)
        let base = UIFont.preferredFont(forTextStyle: style, compatibleWith: label.traitCollection)
        if let weight {
            let descriptor = base.fontDescriptor.addingAttributes([
                .traits: [UIFontDescriptor.TraitKey.weight: weight]
            ])
            label.font = UIFont(descriptor: descriptor, size: base.pointSize)
        } else {
            label.font = base
        }
    }
}
