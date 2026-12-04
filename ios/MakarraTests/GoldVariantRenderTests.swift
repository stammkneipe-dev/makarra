import CoreText
import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Makarra

/// Renders Gold over a bright and a dark backdrop as story PNGs, for picking a look by eye. Runs only
/// with `TEST_RUNNER_GOLD_VARIANTS_DIR` set. Fonts come from local copies (all OFL): `TEST_RUNNER_GOLD_FONT`
/// (Cinzel), `TEST_RUNNER_GOLD_INTER` (Inter Tight), `TEST_RUNNER_GOLD_GEIST` (Geist).
private let environment = ProcessInfo.processInfo.environment
private let variantsDir = environment["GOLD_VARIANTS_DIR"]

@MainActor
struct GoldVariantRenderTests {
    @Test(.enabled(if: variantsDir != nil))
    func rendersEveryStyleOverLightAndDark() throws {
        let font = GoldFont.pack(register("GOLD_FONT"))
        for style in GoldStyle.allCases {
            try write(style: style, font: font, name: "minimal-\(Self.letter(style))")
        }
    }

    @Test(.enabled(if: variantsDir != nil))
    func rendersHairlineInSansFonts() throws {
        let inter: String = try #require(register("GOLD_INTER"))
        let geist: String = try #require(register("GOLD_GEIST"))
        let fonts: [(String, GoldFont)] = [("helvetica", .helveticaNeue), ("inter", .pack(inter)), ("geist", .pack(geist))]
        for (name, font) in fonts {
            try write(style: .hairline, font: font, name: "sans-\(name)")
        }
    }

    private func register(_ key: String) -> String? {
        environment[key].flatMap { GoldPackCache.registerWithCoreText(URL(filePath: $0)) }
    }

    private func write(style: GoldStyle, font: GoldFont, name: String) throws {
        let dir = URL(filePath: try #require(variantsDir))
        let stats = try variantStats()
        for (tone, backdrop) in [("light", Backdrop.bright), ("dark", Backdrop.dark)] {
            let photo = try #require(render(backdrop))
            let canvas = ShareCanvas(background: .photo(photo), stats: stats, options: ShareOptions(style: .gold), goldStyle: style, goldTypeface: font)
            let renderer = ImageRenderer(content: canvas)
            renderer.scale = 1
            renderer.proposedSize = ProposedViewSize(ShareFormat.story.size)
            let png = try #require(renderer.uiImage?.pngData())
            try png.write(to: dir.appending(path: "\(name)-\(tone).png"))
        }
    }

    private static func letter(_ style: GoldStyle) -> String {
        switch style {
        case .line: "a"
        case .hairline: "b"
        case .signature: "c"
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
