import SwiftUI

/// One coordinate space for painting and picking, including both reflected halves.
struct BodyMapArt {
    struct Region: Identifiable {
        let muscle: Muscle
        let path: Path
        var id: Muscle { muscle }
    }

    static let shared = BodyMapSVG().load()
    static let width: CGFloat = 420
    static let height: CGFloat = 440

    var outline = Path()
    var shading = Path()
    var regions: [Region] = []

    func muscle(at point: CGPoint, scale: CGFloat) -> Muscle? {
        if let hit = regions.first(where: { $0.path.contains(point) }) { return hit.muscle }
        // Grow from the actual contours, never from the midpoint of two limbs.
        for radius in stride(from: CGFloat(2), through: 14, by: 2) {
            let style = StrokeStyle(lineWidth: 2 * radius / scale, lineJoin: .round)
            for region in regions where region.path.strokedPath(style).contains(point) {
                return region.muscle
            }
        }
        return nil
    }
}

/// Only the absolute M/L/C/Z subset used by brand/body-map/body-map.svg.
private final class BodyMapSVG: NSObject, XMLParserDelegate {
    private var art = BodyMapArt()
    private var origin: CGFloat = 0
    private var paths: [Muscle: Path] = [:]

    func load() -> BodyMapArt {
        guard let url = Bundle.main.url(forResource: "body-map", withExtension: "svg"),
              let parser = XMLParser(contentsOf: url) else { return art }
        parser.delegate = self
        guard parser.parse() else { return BodyMapArt() }
        art.regions = Muscle.allCases.compactMap { muscle in
            paths[muscle].map { BodyMapArt.Region(muscle: muscle, path: $0) }
        }
        return art
    }

    func parser(
        _ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?,
        qualifiedName qName: String?, attributes: [String: String]
    ) {
        if attributes["id"] == "back" { origin = 220 }
        guard elementName == "path", let data = attributes["d"], let half = path(data) else { return }
        var pair = Path()
        pair.addPath(half, transform: CGAffineTransform(translationX: origin, y: 0))
        pair.addPath(half, transform: CGAffineTransform(translationX: origin + 200, y: 0).scaledBy(x: -1, y: 1))
        if attributes["id"] == "outline" {
            art.outline = pair
            art.outline.addPath(pair, transform: CGAffineTransform(translationX: 220, y: 0))
        } else if let muscle = attributes["data-muscle"].flatMap(Muscle.init(rawValue:)) {
            paths[muscle, default: Path()].addPath(pair)
        } else {
            art.shading.addPath(pair)
        }
    }

    private func path(_ data: String) -> Path? {
        var tokens = data.split(whereSeparator: \.isWhitespace).makeIterator()
        func point() -> CGPoint? {
            guard let x = tokens.next().flatMap(Double.init),
                  let y = tokens.next().flatMap(Double.init) else { return nil }
            return CGPoint(x: x, y: y)
        }
        var result = Path()
        while let command = tokens.next() {
            switch command {
            case "M", "L":
                guard let p = point() else { return nil }
                if command == "M" { result.move(to: p) } else { result.addLine(to: p) }
            case "C":
                guard let a = point(), let b = point(), let end = point() else { return nil }
                result.addCurve(to: end, control1: a, control2: b)
            case "Z": result.closeSubpath()
            default: return nil
            }
        }
        return result
    }
}
