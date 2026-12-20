import SwiftUI

/// The two equal starts under Heute: a free workout, or the existing session builder opened on
/// the body map. Both tiles share one structure - same art height, centered art and labels, the
/// same title block - so they line up; at accessibility sizes they stack.
struct SpontaneousTraining: View {
    let startFree: () -> Void
    let chooseMuscles: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: Theme.Space.row))
            : AnyLayout(HStackLayout(spacing: Theme.Space.row))
        layout {
            tile("Freies Training", detail: "Übungen selbst wählen", identifier: "start-free", action: startFree) {
                Image(systemName: "dumbbell")
                    .font(.largeTitle)
                    .foregroundStyle(Color.kraftInk)
            }
            tile("Muskelgruppen", detail: "Nach Körperregion", identifier: "open-muscle-builder", action: chooseMuscles) {
                BodyMapPreview()
            }
        }
    }

    private func tile(
        _ title: LocalizedStringKey,
        detail: LocalizedStringKey,
        identifier: String,
        action: @escaping () -> Void,
        @ViewBuilder art: () -> some View
    ) -> some View {
        Button(action: action) {
            VStack(spacing: Theme.Space.unit) {
                art()
                    .frame(maxWidth: .infinity)
                    .frame(height: 56)
                Text(title)
                    .typeRole(.sectionHead)
                    .foregroundStyle(Color.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                    .minimumScaleFactor(0.7)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, minHeight: 48, alignment: .top)
                Text(detail)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, minHeight: 36, alignment: .top)
            }
            .frame(maxWidth: .infinity, minHeight: 160, alignment: .top)
            .padding(Theme.Space.cardPad)
            .background(Color.surface, in: .rect(cornerRadius: Theme.Radius.control))
            .overlay {
                RoundedRectangle(cornerRadius: Theme.Radius.control)
                    .strokeBorder(Color.hairline)
            }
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
