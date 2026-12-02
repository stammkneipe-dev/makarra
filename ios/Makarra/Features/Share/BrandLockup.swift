import SwiftUI

/// Plate and "Makarra" on one line, the plate 1.4 times the cap height. Fixed sizes: it is part of
/// the exported image, not of the app's text.
struct BrandLockup: View {
    let mark: LockupMark
    let text: OverlayTint

    var body: some View {
        HStack(spacing: ShareLayout.wordSize * 0.3) {
            plate
                .frame(width: ShareLayout.plateSize, height: ShareLayout.plateSize)
            Text(AppName.current)
                .font(.system(size: ShareLayout.wordSize, weight: .bold))
                .foregroundStyle(mark.wordTint(text: text).color)
                .lineLimit(1)
                .fixedSize()
        }
        .overlayShadow(text)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(AppName.current)
    }

    @ViewBuilder
    private var plate: some View {
        switch mark {
        case .white: FlatPlate(color: .white)
        case .black: FlatPlate(color: .black)
        case .original: Image(.plateMark).resizable().interpolation(.high).aspectRatio(contentMode: .fit)
        }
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
