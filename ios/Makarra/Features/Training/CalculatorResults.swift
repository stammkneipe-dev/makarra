import SwiftUI

struct CalculatorResults: View {
    let sex: CalculatorSex
    let weight: Double?
    let lift: Double?
    let height: Double?
    let age: Double?

    var body: some View {
        if let weight, let lift {
            StrengthScores(sex: sex, weight: weight, lift: lift)
        } else {
            Label("Gewicht und Leistung für Wilks und DOTS eingeben.", systemImage: "dumbbell.fill")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
        }
        if let weight, let height {
            let bmi = Calculators.bmi(weightKg: weight, heightCm: height)
            VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
                if let age {
                    composition(weight: weight, height: height, age: age, bmi: bmi)
                } else {
                    Text("Alter für Körperfett und FFMI ergänzen.")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                }
                bmiMetric(bmi)
            }
            .padding(Theme.Space.cardPad)
            .background(Color.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card))
            Text("Vergleiche nur dieselbe Übung. Körperfett und FFMI sind Schätzungen. Der BMI unterscheidet nicht zwischen Muskeln und Fett.")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
        } else {
            Label("Größe für den BMI, Alter für Körperfett und FFMI ergänzen.", systemImage: "ruler")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
        }
    }

    @ViewBuilder private func composition(weight: Double, height: Double, age: Double, bmi: Double) -> some View {
        let fat = Calculators.bodyFatPercent(bmi: bmi, ageYears: age, sex: sex)
        let ffmi = Calculators.ffmi(weightKg: weight, heightCm: height, bodyFat: fat)
        let normalized = Calculators.normalizedFfmi(ffmi, heightCm: height)
        BodyMetric(
            name: String(localized: "Körperfett"), value: "\(display(fat)) %",
            detail: String(localized: "Schätzung nach Deurenberg"),
            scale: MetricScale(value: fat, axis: 100)
        )
        BodyMetric(
            name: String(localized: "FFMI"), value: display(ffmi),
            detail: String(localized: "Fettfreie Masse pro m²"), scale: MetricScale(value: ffmi, axis: 30)
        )
        BodyMetric(
            name: String(localized: "Auf 1,80 m normiert"), value: display(normalized),
            detail: String(localized: "FFMI"), secondary: true
        )
        Divider()
    }

    // CDC adult BMI categories: https://www.cdc.gov/bmi/adult-calculator/bmi-categories.html
    @ViewBuilder private func bmiMetric(_ bmi: Double) -> some View {
        let adult = (age ?? 0) >= 20
        let category = switch bmi {
        case ..<18.5: String(localized: "Untergewicht")
        case ..<25: String(localized: "Normalgewicht")
        case ..<30: String(localized: "Übergewicht")
        default: String(localized: "Adipositas")
        }
        BodyMetric(
            name: String(localized: "BMI"), value: display(bmi),
            detail: adult ? "\(category) · CDC" : String(localized: "CDC-Kategorien ab 20 Jahren"),
            scale: MetricScale(value: bmi, axis: 40, breaks: adult ? [18.5, 25, 30] : [])
        )
    }
}

private func display(_ value: Double) -> String {
    Calculators.round2(value).formatted(.number.precision(.fractionLength(1)))
}

private struct StrengthScores: View {
    let sex: CalculatorSex
    let weight: Double
    let lift: Double
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size >= .xxLarge ? AnyLayout(VStackLayout()) : AnyLayout(HStackLayout())
        VStack(spacing: Theme.Space.row) {
            layout {
                score(String(localized: "Wilks"), year: "1994", value: Calculators.wilks(liftKg: lift, bodyWeightKg: weight, sex: sex))
                score(String(localized: "DOTS"), year: "2019", value: Calculators.dots(liftKg: lift, bodyWeightKg: weight, sex: sex))
            }
            let ratio = Calculators.round2(lift / weight).formatted(.number.precision(.fractionLength(2)))
            Label("\(ratio) × Körpergewicht", systemImage: "dumbbell.fill")
                .typeRole(.footnote)
                .multilineTextAlignment(.center)
        }
        .padding(Theme.Space.cardPad)
        .background(Color.kraftSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.card))
    }

    private func score(_ name: String, year: String, value: Double) -> some View {
        let points = display(value)
        let description = String(localized: "\(points) Punkte")
        return VStack(spacing: Theme.Space.unit) {
            Text(verbatim: "\(name) · \(year)")
                .typeRole(.footnote)
            Text(points)
                .typeRole(.display)
                .foregroundStyle(Color.kraftInk)
                .contentTransition(.numericText())
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: "\(name) · \(year), \(description)"))
    }
}

private struct BodyMetric: View {
    let name: String
    let value: String
    let detail: String
    var secondary = false
    var scale: MetricScale?
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout())
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            layout {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text(name).typeRole(secondary ? .subhead : .body).bold()
                    if !secondary {
                        Text(detail).typeRole(.footnote).foregroundStyle(Color.inkSecondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Text(value).typeRole(secondary ? .body : .metric).monospacedDigit()
            }
            scale
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: "\(name), \(value), \(detail)"))
    }
}

/// Numeric rulers expand for outliers. Only adult BMI has category breaks.
private struct MetricScale: View {
    let value: Double
    let axis: Int
    var breaks: [Double] = []

    var body: some View {
        let end = max(axis, Int(ceil(value / 10)) * 10)
        HStack(spacing: Theme.Space.row) {
            Text(verbatim: "0")
            GeometryReader { proxy in
                let width = max(0, proxy.size.width - 12)
                let x = width * value / Double(end)
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.hairline).frame(height: 6)
                    Capsule().fill(Color.kraft).frame(width: x + 6, height: 6)
                    ForEach(breaks, id: \.self) { mark in
                        Rectangle().fill(Color.ink).frame(width: 2, height: 12)
                            .offset(x: 5 + width * mark / Double(end))
                    }
                    Circle().fill(Color.surface).strokeBorder(Color.ink, lineWidth: 3)
                        .frame(width: 12, height: 12)
                        .offset(x: x)
                }
            }
            .frame(height: 12)
            Text(verbatim: axis == 100 ? "\(end) %" : "\(end)")
        }
        .typeRole(.caption)
        .foregroundStyle(Color.inkSecondary)
    }
}
