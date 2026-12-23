import SwiftUI

/// Solid buttons for the Einführung. Glass and toolbar buttons fail the audit's contrast and
/// Dynamic Type checks. Primary uses paper text on the stronger kraftFillStrong token: white on
/// the 5.1:1 kraftFill did not pass the hardware audit, and the stronger fill also keeps text and
/// fill distinct from the page in both modes.
struct FirstRunButtonStyle: ButtonStyle {
    enum Kind { case primary, secondary, quiet }
    let kind: Kind
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .typeRole(.body)
            .fontWeight(kind == .primary ? .semibold : .regular)
            .multilineTextAlignment(.center)
            .foregroundStyle(kind == .primary ? Color.paper : Color.ink)
            .frame(maxWidth: kind == .quiet ? nil : .infinity)
            .padding(.vertical, kind == .quiet ? Theme.Space.row : Theme.Space.cardPad - Theme.Space.unit)
            .padding(.horizontal, Theme.Space.cardPad)
            .frame(minHeight: 44)
            .background(background, in: .capsule)
            .opacity(isEnabled ? (configuration.isPressed ? 0.8 : 1) : 0.5)
            .contentShape(.capsule)
    }

    private var background: Color {
        switch kind {
        case .primary: Color.kraftFillStrong
        case .secondary, .quiet: Color.surface
        }
    }
}

extension ButtonStyle where Self == FirstRunButtonStyle {
    static var firstRunPrimary: Self { FirstRunButtonStyle(kind: .primary) }
    static var firstRunSecondary: Self { FirstRunButtonStyle(kind: .secondary) }
    static var firstRunQuiet: Self { FirstRunButtonStyle(kind: .quiet) }
}
