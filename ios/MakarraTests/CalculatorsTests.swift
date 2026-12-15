import Foundation
import Testing

@testable import Makarra

/// The shared vectors (issue #290): `data/calculators-vectors.json`, the same file the TS
/// and Kotlin tests read. One wrong port fails on every platform.
struct CalculatorsTests {
    struct VectorFile: Decodable {
        let vectors: [Vector]
    }

    struct Vector: Decodable {
        struct Inputs: Decodable {
            let sex: CalculatorSex
            let ageYears: Double
            let bodyWeightKg: Double
            let heightCm: Double
            let liftKg: Double

            var calculatorInputs: CalculatorInputs {
                CalculatorInputs(
                    sex: sex, ageYears: ageYears, bodyWeightKg: bodyWeightKg,
                    heightCm: heightCm, liftKg: liftKg
                )
            }
        }

        let name: String
        let inputs: Inputs
        let expected: Expected
    }

    enum Expected: Decodable, Equatable {
        case invalid(fields: [CalculatorField])
        case ok(
            bmi: Double,
            bodyFatPercent: Double,
            ffmi: Double,
            normalizedFfmi: Double,
            wilks: Double,
            dots: Double
        )

        private enum Kind: String, Decodable { case invalid, ok }
        private enum FieldKeys: String, CodingKey { case fields }
        private enum ValueKeys: String, CodingKey {
            case bmi, bodyFatPercent, ffmi, normalizedFfmi, wilks, dots
        }

        init(from decoder: any Decoder) throws {
            let kind = try decoder.container(keyedBy: KindKey.self)
            switch try kind.decode(Kind.self, forKey: .kind) {
            case .invalid:
                self = .invalid(fields: try decoder.container(keyedBy: FieldKeys.self).decode(
                    [CalculatorField].self, forKey: .fields
                ))
            case .ok:
                let values = try decoder.container(keyedBy: ValueKeys.self)
                self = .ok(
                    bmi: try values.decode(Double.self, forKey: .bmi),
                    bodyFatPercent: try values.decode(Double.self, forKey: .bodyFatPercent),
                    ffmi: try values.decode(Double.self, forKey: .ffmi),
                    normalizedFfmi: try values.decode(Double.self, forKey: .normalizedFfmi),
                    wilks: try values.decode(Double.self, forKey: .wilks),
                    dots: try values.decode(Double.self, forKey: .dots)
                )
            }
        }

        enum KindKey: String, CodingKey { case kind }

        var result: CalculatorResult {
            switch self {
            case .invalid(let fields): return .invalid(fields: fields)
            case .ok(let bmi, let bodyFat, let ffmi, let normalized, let wilks, let dots):
                return .ok(
                    bmi: bmi, bodyFatPercent: bodyFat, ffmi: ffmi,
                    normalizedFfmi: normalized, wilks: wilks, dots: dots
                )
            }
        }
    }

    @Test func sharedVectors() throws {
        let url = try #require(
            Bundle.allBundles.lazy.compactMap {
                $0.url(forResource: "calculators-vectors", withExtension: "json")
            }.first
        )
        let file = try MakarraJSON.decode(VectorFile.self, from: Data(contentsOf: url))
        #expect(!file.vectors.isEmpty)
        for vector in file.vectors {
            let result = Calculators.result(vector.inputs.calculatorInputs)
            #expect(result == vector.expected.result, Comment(stringLiteral: "vector \(vector.name)"))
        }
    }

    /// Solvetutor's worked Wilks example: denominator 749.0643138741 at 83 kg.
    @Test func wilksPublishedExample() {
        let score = Calculators.wilks(liftKg: 500, bodyWeightKg: 83, sex: .male)
        #expect(Calculators.round2(score) == 333.75)
    }

    @Test func validationNamesEveryBadField() {
        let inputs = CalculatorInputs(sex: .female, ageYears: 13, bodyWeightKg: 25, heightCm: 300, liftKg: 700)
        #expect(
            Calculators.result(inputs)
                == .invalid(fields: [.bodyWeightKg, .heightCm, .ageYears, .liftKg])
        )
    }
}
