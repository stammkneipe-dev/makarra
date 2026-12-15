import Foundation

/// The small calculators next to e1RM (issue #290): a 1:1 port of `src/domain/one-rep-max.ts`.
/// The shared vectors in `data/calculators-vectors.json` pin all three platforms together.
enum CalculatorSex: String, Sendable, Codable, CaseIterable {
    case male, female
}

enum CalculatorField: String, Sendable, Codable, CaseIterable {
    case bodyWeightKg, heightCm, ageYears, liftKg
}

struct CalculatorInputs: Sendable, Equatable {
    var sex: CalculatorSex
    var ageYears: Double
    var bodyWeightKg: Double
    var heightCm: Double
    var liftKg: Double
}

enum CalculatorResult: Sendable, Equatable {
    case invalid(fields: [CalculatorField])
    case ok(
        bmi: Double,
        bodyFatPercent: Double,
        ffmi: Double,
        normalizedFfmi: Double,
        wilks: Double,
        dots: Double
    )
}

/// The 1:1 port: Horner polynomials in the same order and every value rounded to two decimals,
/// so the vectors match the TypeScript bit for bit.
enum Calculators {
    static let bodyWeightRange: ClosedRange<Double> = 30...300
    static let heightRange: ClosedRange<Double> = 100...250
    static let ageRange: ClosedRange<Double> = 14...100
    static let liftRange: ClosedRange<Double> = 1...600

    static func round2(_ value: Double) -> Double {
        (value * 100).rounded() / 100
    }

    /// c0 + x(c1 + x(c2 + …)), the same order as the TS `reduceRight`.
    private static func horner(_ x: Double, _ coefficients: [Double]) -> Double {
        coefficients.reversed().reduce(0) { sum, coefficient in coefficient + x * sum }
    }

    static func heightMetres(_ heightCm: Double) -> Double { heightCm / 100 }

    static func bmi(weightKg: Double, heightCm: Double) -> Double {
        let height = heightMetres(heightCm)
        return weightKg / (height * height)
    }

    static func bodyFatPercent(bmi: Double, ageYears: Double, sex: CalculatorSex) -> Double {
        let sexFactor: Double = sex == .male ? 1 : 0
        let estimate = 1.2 * bmi + 0.23 * ageYears - 10.8 * sexFactor - 5.4
        return min(60, max(2, estimate))
    }

    static func ffmi(weightKg: Double, heightCm: Double, bodyFat: Double) -> Double {
        let height = heightMetres(heightCm)
        let fatFreeMass = weightKg * (1 - bodyFat / 100)
        return fatFreeMass / (height * height)
    }

    static func normalizedFfmi(_ ffmi: Double, heightCm: Double) -> Double {
        ffmi + 6.1 * (1.8 - heightMetres(heightCm))
    }

    /// Original Wilks (1994), scale 500, bodyweight clamped to the published range.
    static func wilks(liftKg: Double, bodyWeightKg: Double, sex: CalculatorSex) -> Double {
        let weight: Double
        let denominator: Double
        switch sex {
        case .male:
            weight = min(201.9, max(40, bodyWeightKg))
            denominator = horner(weight, [-216.0475144, 16.2606339, -0.002388645, -0.00113732, 7.01863e-6, -1.291e-8])
        case .female:
            weight = min(154.53, max(26.51, bodyWeightKg))
            denominator = horner(
                weight,
                [594.31747775582, -27.23842536447, 0.82112226871, -0.00930733913, 4.731582e-5, -9.054e-8]
            )
        }
        return liftKg / denominator * 500
    }

    /// DOTS (Konertz/BVDK 2019), scale 500, bodyweight clamped to the published range.
    static func dots(liftKg: Double, bodyWeightKg: Double, sex: CalculatorSex) -> Double {
        let weight: Double
        let denominator: Double
        switch sex {
        case .male:
            weight = min(210, max(40, bodyWeightKg))
            denominator = horner(weight, [-307.75076, 24.0900756, -0.1918759221, 0.0007391293, -0.000001093])
        case .female:
            weight = min(150, max(40, bodyWeightKg))
            denominator = horner(weight, [-57.96288, 13.6175032, -0.1126655495, 0.0005158568, -0.0000010706])
        }
        return liftKg / denominator * 500
    }

    static func result(_ inputs: CalculatorInputs) -> CalculatorResult {
        var fields: [CalculatorField] = []
        if !bodyWeightRange.contains(inputs.bodyWeightKg) { fields.append(.bodyWeightKg) }
        if !heightRange.contains(inputs.heightCm) { fields.append(.heightCm) }
        if !ageRange.contains(inputs.ageYears) { fields.append(.ageYears) }
        if !liftRange.contains(inputs.liftKg) { fields.append(.liftKg) }
        if !fields.isEmpty { return .invalid(fields: fields) }

        let bmiValue = bmi(weightKg: inputs.bodyWeightKg, heightCm: inputs.heightCm)
        let bodyFat = bodyFatPercent(bmi: bmiValue, ageYears: inputs.ageYears, sex: inputs.sex)
        let ffmiValue = ffmi(weightKg: inputs.bodyWeightKg, heightCm: inputs.heightCm, bodyFat: bodyFat)

        return .ok(
            bmi: round2(bmiValue),
            bodyFatPercent: round2(bodyFat),
            ffmi: round2(ffmiValue),
            normalizedFfmi: round2(normalizedFfmi(ffmiValue, heightCm: inputs.heightCm)),
            wilks: round2(wilks(liftKg: inputs.liftKg, bodyWeightKg: inputs.bodyWeightKg, sex: inputs.sex)),
            dots: round2(dots(liftKg: inputs.liftKg, bodyWeightKg: inputs.bodyWeightKg, sex: inputs.sex))
        )
    }
}
