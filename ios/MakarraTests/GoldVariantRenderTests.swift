import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Makarra

/// Renders Gold over a bright and a dark backdrop as story PNGs, for judging the look by eye. Runs
/// only with `TEST_RUNNER_GOLD_VARIANTS_DIR` and `TEST_RUNNER_GOLD_PACK` (a Gold pack JSON) set. The
/// pack goes through `GoldPackCache` like a download, so the render uses the font the app would.
private let environment = ProcessInfo.processInfo.environment
private let variantsDir = environment["GOLD_VARIANTS_DIR"]
private let packPath = environment["GOLD_PACK"]

@MainActor
struct GoldVariantRenderTests {
    @Test(.enabled(if: variantsDir != nil && packPath != nil))
    func rendersHairlineWithThePack() throws {
        let dir = URL(filePath: try #require(variantsDir))
        let pack = try MakarraJSON.decode(GoldPack.self, from: Data(contentsOf: URL(filePath: try #require(packPath))))
        let cache = GoldPackCache(directory: URL.temporaryDirectory.appending(path: "GoldVariantPack-\(UUID().uuidString)", directoryHint: .isDirectory))
        defer { cache.purge() }
        let name: String = try #require(cache.store(pack, expiresAt: Date().addingTimeInterval(600)))
        // Light and Medium come from the one variable font, not from a fallback.
        let light = GoldType.uiFont(.pack(name), size: 72, weight: .light)
        let medium = GoldType.uiFont(.pack(name), size: 24, weight: .medium)
        #expect(light.familyName == "Inter Tight")
        #expect(light.fontName.hasSuffix("_Light"))
        #expect(medium.fontName.hasSuffix("_Medium"))

        let stats = try variantStats()
        for (tone, backdrop) in [("light", Backdrop.bright), ("dark", Backdrop.dark)] {
            let photo = try #require(render(backdrop))
            let canvas = ShareCanvas(background: .photo(photo), stats: stats, options: ShareOptions(style: .gold), goldFont: name)
            let renderer = ImageRenderer(content: canvas)
            renderer.scale = 1
            renderer.proposedSize = ProposedViewSize(ShareFormat.story.size)
            let png = try #require(renderer.uiImage?.pngData())
            try png.write(to: dir.appending(path: "\(GoldStyle.current.rawValue)-inter-\(tone).png"))
        }
    }

    private func render(_ backdrop: Backdrop) -> UIImage? {
        let renderer = ImageRenderer(content: backdrop.frame(width: 1080, height: 1920))
        renderer.scale = 1
        return renderer.uiImage
    }
}

/// Photo stand-ins: soft light sources over a floor, no real pictures.
private struct Backdrop: View {
    let base: [Color]
    let lights: [(Color, UnitPoint, CGFloat)]

    static let bright = Backdrop(
        base: [Color(red: 0.86, green: 0.84, blue: 0.80), Color(red: 0.78, green: 0.74, blue: 0.68), Color(red: 0.62, green: 0.58, blue: 0.52)],
        lights: [(.white, UnitPoint(x: 0.25, y: 0.12), 520), (Color(red: 1, green: 0.95, blue: 0.85), UnitPoint(x: 0.85, y: 0.3), 420),
                 (Color(red: 0.55, green: 0.58, blue: 0.62), UnitPoint(x: 0.6, y: 0.7), 380)]
    )

    static let dark = Backdrop(
        base: [Color(red: 0.13, green: 0.14, blue: 0.16), Color(red: 0.07, green: 0.07, blue: 0.08), Color(red: 0.03, green: 0.03, blue: 0.03)],
        lights: [(Color(red: 0.95, green: 0.75, blue: 0.45), UnitPoint(x: 0.75, y: 0.1), 360), (Color(red: 0.35, green: 0.4, blue: 0.5), UnitPoint(x: 0.15, y: 0.45), 420),
                 (Color(red: 0.5, green: 0.35, blue: 0.2), UnitPoint(x: 0.7, y: 0.8), 300)]
    )

    var body: some View {
        ZStack {
            LinearGradient(colors: base, startPoint: .top, endPoint: .bottom)
            ForEach(lights.indices, id: \.self) { index in
                let light = lights[index]
                RadialGradient(colors: [light.0.opacity(0.85), light.0.opacity(0)], center: light.1, startRadius: 0, endRadius: light.2)
            }
            // A few vertical bars like racks and windows, blurred as if out of focus.
            HStack(spacing: 140) {
                ForEach(0..<5, id: \.self) { _ in Rectangle().fill(.black.opacity(0.18)).frame(width: 60) }
            }
            .blur(radius: 30)
        }
    }
}

private func variantStats() throws -> WorkoutShareStats {
    let sets = (1...3).map { #"{"id":"b\#($0)","set_number":\#($0),"reps":5,"weight_kg":102.5,"duration_s":null,"distance_m":null,"level":null}"# }
    let exercise = #"{"id":"e1","exercise_id":"bench","exercise_name":"Bankdrücken","exercise_name_de":null,"position":0,"notes":null,"sets":[\#(sets.joined(separator: ","))]}"#
    let json = #"{"id":"w-v","client_request_id":null,"performed_on":"2026-12-04","type":"strength","notes":null,"exercises":[\#(exercise)],"created_at":"2026-12-04T18:00:00.000Z","updated_at":"2026-12-04T18:00:00.000Z"}"#
    guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(json.utf8)) else { throw CocoaError(.coderReadCorrupt) }
    return WorkoutShareStats(workout: workout, durationSeconds: 3_600)
}
