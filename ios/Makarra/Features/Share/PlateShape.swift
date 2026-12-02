import SwiftUI

/// The app icon's weight plate as a flat mark: outer ring, inner ring, and center hole. Filled
/// even-odd, each circle toggles the fill: the rim, the groove as a gap, the body, and the hole,
/// on a transparent background. Three circles would fill the center; the fourth opens the hole.
/// Measured on the 1024 px icon: outer radius 336, groove at 258 to 270, hole 58. The groove is
/// drawn wider than in the icon (236 to 262) so it still reads at mark size.
struct PlateShape: Shape {
    /// Outer edge, groove outer edge, groove inner edge, hole; relative to the outer radius.
    static let radii: [CGFloat] = [1, 262.0 / 336, 236.0 / 336, 58.0 / 336]

    func path(in rect: CGRect) -> Path {
        let outer = min(rect.width, rect.height) / 2
        let center = CGPoint(x: rect.midX, y: rect.midY)
        var path = Path()
        for ratio in Self.radii {
            let radius = outer * ratio
            path.addEllipse(in: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
        }
        return path
    }
}

/// The flat plate, filled even-odd in one colour.
struct FlatPlate: View {
    let color: Color

    var body: some View {
        PlateShape()
            .fill(color, style: FillStyle(eoFill: true))
            .aspectRatio(1, contentMode: .fit)
    }
}
