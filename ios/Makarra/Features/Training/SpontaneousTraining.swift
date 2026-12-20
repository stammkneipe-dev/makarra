import SwiftUI

/// The two equal starts under Heute: a free workout, or the existing session builder opened on
/// the body map. Both tiles are one button each; at accessibility sizes they stack.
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
                    .font(.title2)
                    .foregroundStyle(Color.kraftInk)
            }
            tile("Muskelgruppen", detail: "Nach Körperregion", identifier: "open-muscle-builder", action: chooseMuscles) {
                BodyMapPreview()
                    .frame(height: 56)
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
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                art()
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(title)
                    .typeRole(.sectionHead)
                    .foregroundStyle(Color.ink)
                    .lineLimit(2)
                    .minimumScaleFactor(0.75)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                Text(detail)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, minHeight: 120, alignment: .leading)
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

    var body: some View {
        Canvas { context, size in
            let scale = min(size.width / BodyMapArt.width, size.height / BodyMapArt.height)
            context.translateBy(
                x: (size.width - BodyMapArt.width * scale) / 2,
                y: (size.height - BodyMapArt.height * scale) / 2
            )
            context.scaleBy(x: scale, y: scale)
            context.fill(art.outline, with: .color(Color.ink.opacity(0.16)), style: FillStyle(eoFill: true))
            context.fill(art.shading, with: .color(Color.ink.opacity(0.12)))
            for region in art.regions {
                context.fill(region.path, with: .color(Color.kraft.opacity(0.38)))
            }
        }
        .accessibilityHidden(true)
    }
}
