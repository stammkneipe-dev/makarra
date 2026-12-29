import SwiftUI

struct SpontaneousTraining: View {
    let startFree: () -> Void
    let chooseMuscles: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        action(String(localized: "Freies Training"), detail: String(localized: "Übungen selbst wählen"), identifier: "start-free", start: startFree) {
            Image(systemName: "dumbbell")
                .font(.title)
                .foregroundStyle(Color.kraftInk)
        }
        action(String(localized: "Muskelgruppen"), detail: String(localized: "Nach Körperregion"), identifier: "open-muscle-builder", start: chooseMuscles) {
            BodyMapPreview()
        }
    }

    private func action(
        _ title: String,
        detail: String,
        identifier: String,
        start: @escaping () -> Void,
        @ViewBuilder art: () -> some View
    ) -> some View {
        Button(action: start) {
            HStack(spacing: Theme.Space.cardGap) {
                if !typeSize.isAccessibilitySize {
                    art()
                        .frame(width: 52, height: 48)
                        .accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    ScaledLabel(text: title, style: .headline, weight: .semibold)
                    ScaledLabel(text: detail, style: .subheadline, colorName: "inkSecondary")
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.forward")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
            .padding(.vertical, Theme.Space.unit)
            .frame(minHeight: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(identifier)
        .accessibilityHint(String(localized: "Doppeltippen, um zu starten"))
    }
}

/// The existing body graphic as a still preview: no picking, no network, no second drawing.
struct BodyMapPreview: View {
    private let art = BodyMapArt.shared
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        Canvas { context, size in
            let scale = min(size.width / BodyMapArt.width, size.height / BodyMapArt.height)
            context.translateBy(
                x: (size.width - BodyMapArt.width * scale) / 2,
                y: (size.height - BodyMapArt.height * scale) / 2
            )
            context.scaleBy(x: scale, y: scale)
            context.fill(art.outline, with: .color(Color.ink.opacity(outlineOpacity)), style: FillStyle(eoFill: true))
            context.fill(art.shading, with: .color(Color.ink.opacity(shadingOpacity)))
            for region in art.regions {
                context.fill(region.path, with: .color(Color.kraft.opacity(regionOpacity)))
            }
        }
        .accessibilityHidden(true)
    }

    /// Dark mode needs stronger fills on the near-black surface to keep the figure readable.
    private var outlineOpacity: Double { colorScheme == .dark ? 0.5 : 0.16 }
    private var shadingOpacity: Double { colorScheme == .dark ? 0.35 : 0.12 }
    private var regionOpacity: Double { colorScheme == .dark ? 0.75 : 0.38 }
}
