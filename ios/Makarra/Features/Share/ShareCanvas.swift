import SwiftUI
import UIKit

/// What sits behind the overlay: the user's photo, or a plain background so sharing works without one.
enum ShareBackground {
    case photo(UIImage)
    case paper
    case dark

    /// The text colour that reads on a plain background; a photo keeps the user's choice.
    var suggestedTint: OverlayTint? {
        switch self {
        case .photo: nil
        case .paper: .black
        case .dark: .white
        }
    }
}

/// The exported image at its pixel size: background, a scrim behind the stats on photos, the stats
/// block, and the corner lockup. The editor shows the same view scaled down.
struct ShareCanvas: View {
    let background: ShareBackground
    let stats: WorkoutShareStats
    let options: ShareOptions
    /// The registered Gold pack font; nil draws Gold in Helvetica Neue.
    var goldFont: String?
    /// The still image freezes the sheen; the video's base frame has none and adds it per frame.
    var goldMode = GoldOverlay.Mode.gold(sheen: GoldSheen.stillPhase)

    var body: some View {
        let size = options.format.size
        let layout = ShareLayout(canvas: size, edge: options.edge, corner: options.corner)
        ZStack(alignment: .topLeading) {
            BackgroundLayer(background: background)
                .frame(width: size.width, height: size.height)
                .clipped()
            if case .photo = background {
                // Gold reads best on a dark scrim, whatever the text colour says.
                Scrim(edge: options.edge, tint: options.style == .gold ? .white : options.tint)
                    .frame(width: size.width, height: size.height)
            }
            // Tall content truncates at the frame instead of spilling into the safe zones;
            // the clip must precede the offset, or it clips in un-offset coordinates.
            if options.style == .gold {
                GoldOverlay(stats: stats, exercise: options.chosenExercise, font: GoldFont(pack: goldFont), mode: goldMode, edge: options.edge)
                    .frame(width: layout.statsFrame.width, height: layout.statsFrame.height)
                    .clipped()
                    .offset(x: layout.statsFrame.minX, y: layout.statsFrame.minY)
            } else {
                StatsOverlay(style: options.style, stats: stats, tint: options.tint, exercise: options.chosenExercise)
                    .frame(width: layout.statsFrame.width, height: layout.statsFrame.height, alignment: options.edge == .top ? .top : .bottom)
                    .clipped()
                    .offset(x: layout.statsFrame.minX, y: layout.statsFrame.minY)
            }
            BrandLockup(text: options.tint)
                .frame(width: layout.lockupFrame.width, height: layout.lockupFrame.height, alignment: options.corner.isLeading ? .leading : .trailing)
                .offset(x: layout.lockupFrame.minX, y: layout.lockupFrame.minY)
        }
        .frame(width: size.width, height: size.height)
        .environment(\.colorScheme, .light)
        .environment(\.dynamicTypeSize, .large)
    }
}

private struct BackgroundLayer: View {
    let background: ShareBackground

    var body: some View {
        switch background {
        case .photo(let image):
            Image(uiImage: image)
                .resizable()
                .scaledToFill()
        case .paper:
            Color.paper
        case .dark:
            Color(white: 0.07)
        }
    }
}

/// A gradient from the stats edge to the middle, dark behind white text and light behind black.
private struct Scrim: View {
    let edge: OverlayEdge
    let tint: OverlayTint

    var body: some View {
        let shade = tint == .white ? Color.black : Color.white
        LinearGradient(
            stops: [.init(color: shade.opacity(0.55), location: 0), .init(color: shade.opacity(0), location: 0.5)],
            startPoint: edge == .top ? .top : .bottom,
            endPoint: edge == .top ? .bottom : .top
        )
    }
}
