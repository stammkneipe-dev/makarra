import Foundation
import Testing

@testable import Makarra

/// The shared vectors (ADR-029): `data/plates-vectors.json`, the same file the TS
/// and Kotlin tests read. One wrong port fails on every platform.
struct PlatesTests {
    struct VectorFile: Decodable {
        let vectors: [Vector]
    }

    struct Vector: Decodable {
        let name: String
        let targetKg: Double
        let barKg: Double
        let enabledPlates: [Double]
        let expected: Expected
    }

    enum Expected: Decodable, Equatable {
        case exact(perSide: [Double])
        case nearest(perSide: [Double], loadKg: Double, deltaKg: Double)
        case belowBar
        case noPlates

        private enum Kind: String, Decodable { case exact, nearest, belowBar, noPlates }
        private enum Keys: String, CodingKey { case perSide, loadKg, deltaKg }

        init(from decoder: any Decoder) throws {
            let container = try decoder.container(keyedBy: KindOrField.self)
            switch try container.decode(Kind.self, forKey: .kind) {
            case .exact:
                let fields = try decoder.container(keyedBy: Keys.self)
                self = .exact(perSide: try fields.decode([Double].self, forKey: .perSide))
            case .nearest:
                let fields = try decoder.container(keyedBy: Keys.self)
                self = .nearest(
                    perSide: try fields.decode([Double].self, forKey: .perSide),
                    loadKg: try fields.decode(Double.self, forKey: .loadKg),
                    deltaKg: try fields.decode(Double.self, forKey: .deltaKg)
                )
            case .belowBar: self = .belowBar
            case .noPlates: self = .noPlates
            }
        }

        enum KindOrField: String, CodingKey { case kind }

        var result: PlatesPerSide {
            switch self {
            case .exact(let perSide): return .exact(perSide: perSide)
            case .nearest(let perSide, let loadKg, let deltaKg):
                return .nearest(perSide: perSide, loadKg: loadKg, deltaKg: deltaKg)
            case .belowBar: return .belowBar
            case .noPlates: return .noPlates
            }
        }
    }

    @Test func sharedVectors() throws {
        let url = try #require(Bundle.allBundles.lazy.compactMap { $0.url(forResource: "plates-vectors", withExtension: "json") }.first)
        let file = try MakarraJSON.decode(VectorFile.self, from: Data(contentsOf: url))
        #expect(!file.vectors.isEmpty)
        for vector in file.vectors {
            let result = platesPerSide(targetKg: vector.targetKg, barKg: vector.barKg, enabledPlates: vector.enabledPlates)
            #expect(result == vector.expected.result, Comment(stringLiteral: "vector \(vector.name)"))
        }
    }

    @Test func hintWords() {
        let exact = PlateHint.text(.exact(perSide: [20, 10, 2.5]))
        #expect(exact?.visible == "20 · 10 · 2,5")
        #expect(exact?.spoken == "pro Seite 20, 10 und 2,5 Kilogramm.")
        let nearest = PlateHint.text(.nearest(perSide: [20, 10], loadKg: 90, deltaKg: -2.5))
        #expect(nearest?.visible == "≈ 20 · 10 (−2,5 kg)")
        #expect(PlateHint.text(.belowBar)?.visible == "nur Stange")
        #expect(PlateHint.text(.exact(perSide: []))?.visible == "nur Stange")
        #expect(PlateHint.text(.noPlates) == nil)
    }

    @Test func profileWithoutPlatesKeysUsesDefaults() throws {
        let json = #"{"display_name":"A","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
        let profile = try MakarraJSON.decode(Profile.self, from: Data(json.utf8))
        #expect(profile.plateSettings == .defaultSettings)
    }

    @Test func profileWithPlatesKeys() throws {
        let json = #"{"display_name":"A","height_cm":null,"weekly_strength_target":3,"bar_weight_kg":15,"enabled_plates_kg":[20,10],"plate_colors":{"25":"blue"},"latest_bodyweight":null}"#
        let profile = try MakarraJSON.decode(Profile.self, from: Data(json.utf8))
        #expect(profile.plateSettings.barKg == 15)
        #expect(profile.plateSettings.enabledPlatesKg == [20, 10])
        #expect(profile.plateSettings.colorKey(for: 25) == "blue")
    }

    @Test func plateColorFallbackAndReset() throws {
        var settings = PlateSettings(plateColors: ["25": "blue", "10": "pink", "7": "red"])
        #expect(settings.colorKey(for: 25) == "blue")
        #expect(settings.colorKey(for: 10) == "green")
        #expect(settings.colorKey(for: 2.5) == "red")
        #expect(settings.colorKey(for: 1.25) == "silver")

        let json = #"{"display_name":"A","height_cm":null,"weekly_strength_target":3,"plate_colors":{"25":"blue"},"latest_bodyweight":null}"#
        let profile = try MakarraJSON.decode(Profile.self, from: Data(json.utf8))
        var draft = ProfileDraft(profile)
        draft.resetColors()
        #expect(draft.plateColors.isEmpty)
        settings.plateColors = draft.plateColors
        #expect(settings.colorKey(for: 25) == "red")
    }
}
