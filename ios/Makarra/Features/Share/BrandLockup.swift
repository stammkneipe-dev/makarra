import SwiftUI

/// The grey plate (asset `PlateMark`, cut from the tinted app icon, transparent outside and in the
/// hole) and "Makarra" in the overlay text colour, on one line. Fixed sizes: it is part of the
/// exported image, not of the app's text.
struct BrandLockup: View {
    let text: OverlayTint

    var body: some View {
        HStack(spacing: ShareLayout.wordSize * 0.3) {
            Image(.plateMark)
                .resizable()
                .interpolation(.high)
                .aspectRatio(contentMode: .fit)
                .frame(width: ShareLayout.plateSize, height: ShareLayout.plateSize)
                // A faint dark edge keeps the grey rim apart from a light photo; on dark ones it disappears.
                .shadow(color: .black.opacity(0.35), radius: 3, x: 0, y: 1)
            Text(AppName.current)
                .font(.system(size: ShareLayout.wordSize, weight: .bold))
                .foregroundStyle(text.color)
                .lineLimit(1)
                .fixedSize()
                .overlayShadow(text)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(AppName.current)
    }
}

extension OverlayTint {
    var color: Color {
        switch self {
        case .white: .white
        case .black: .black
        }
    }

    /// A soft shadow in the opposite colour keeps text legible on busy photos.
    var shadow: Color {
        switch self {
        case .white: .black.opacity(0.45)
        case .black: .white.opacity(0.4)
        }
    }
}

extension View {
    func overlayShadow(_ tint: OverlayTint) -> some View {
        shadow(color: tint.shadow, radius: 6, x: 0, y: 2)
    }
}
