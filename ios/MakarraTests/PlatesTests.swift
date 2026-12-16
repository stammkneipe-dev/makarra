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
        #expect(exact?.visible == "20 + 10 + 2,5 kg pro Seite")
        #expect(exact?.spoken == "pro Seite 20, 10 und 2,5 Kilogramm.")
        #expect(PlateHint.text(.exact(perSide: [20, 20]))?.visible == "20 + 20 kg pro Seite")
        let nearest = PlateHint.text(.nearest(perSide: [20, 10], loadKg: 90, deltaKg: -2.5))
        #expect(nearest?.visible == "≈ 20 + 10 kg pro Seite · Last −2,5 kg")
        #expect(nearest?.spoken == "pro Seite 20 und 10 Kilogramm. nächstes Gewicht 90 Kilogramm, minus 2,5 Kilogramm.")
        #expect(PlateHint.text(.nearest(perSide: [], loadKg: 20, deltaKg: 1.25))?.visible == "≈ nur Stange · Last +1,25 kg")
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

    /// Migration 0029: a catalog barbell exercise carries its equipment into the live draft.
    @Test func catalogBarbellPlanDraftCarriesEquipment() throws {
        let json = """
        {"id":"p1","client_request_id":null,"planned_on":"2026-12-14","title":"Push","notes":null,"status":"planned","session_id":null,
         "exercises":[{"id":"pe1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","exercise_display_name":"Bankdrücken","exercise_measure":"reps","exercise_equipment":"barbell","position":1,"notes":null,"superset":null,"warmup_sets":[],"sets":[{"id":"ps1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"warmup":false}]}],
         "created_at":"2026-12-14T00:00:00Z","updated_at":"2026-12-14T00:00:00Z","program_run_id":null,"program_session":null}
        """
        let plan = try MakarraJSON.decode(Plan.self, from: Data(json.utf8))
        let day = try #require(CalendarDate("2026-12-14"))
        let draft = WorkoutDraft.from(plan: plan, performedOn: day, clientRequestID: "req-1")
        #expect(draft.exercises.first?.equipment == .barbell)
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
