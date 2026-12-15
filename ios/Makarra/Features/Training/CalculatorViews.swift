import SwiftUI

/// The compact calculator card next to e1RM (issue #290): body data in, BMI, body fat, FFMI,
/// Wilks and DOTS out. The math is `Calculators`, the shared port of `src/domain/calculators.ts`.
struct CalculatorSection: View {
    /// The best current e1RM, pre-filled into the lift field.
    let liftKg: Double?

    var body: some View {
        Section {
            CalculatorCard(liftKg: liftKg)
        } header: {
            Text("Rechner")
        } footer: {
            Text(
                "Körperfett schätzt Deurenberg aus BMI, Alter und Geschlecht, FFMI normiert Kouri auf 1,80 m. Wilks (1994) und DOTS (2019) sind Vergleichszahlen, keine Messung. Gewicht 30–300 kg, Größe 100–250 cm, Alter 14–100, Leistung 1–600 kg."
            )
        }
        .listRowBackground(Color.surface)
    }
}

struct CalculatorCard: View {
    @State private var sex = CalculatorSex.male
    @State private var ageText = ""
    @State private var weightText = ""
    @State private var heightText = ""
    @State private var liftText: String

    init(liftKg: Double?) {
        _liftText = State(initialValue: liftKg.map(Self.text) ?? "")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            Picker("Geschlecht", selection: $sex) {
                Text("Männlich").tag(CalculatorSex.male)
                Text("Weiblich").tag(CalculatorSex.female)
            }
            .pickerStyle(.segmented)

            Grid(horizontalSpacing: Theme.Space.row, verticalSpacing: Theme.Space.row) {
                GridRow {
                    field("Gewicht", unit: "kg", text: $weightText, field: .bodyWeightKg)
                    field("Größe", unit: "cm", text: $heightText, field: .heightCm)
                }
                GridRow {
                    field("Alter", unit: "Jahre", text: $ageText, field: .ageYears)
                    field("Leistung", unit: "kg", text: $liftText, field: .liftKg)
                }
            }

            results
        }
        .padding(.vertical, Theme.Space.row)
    }

    private func field(
        _ title: LocalizedStringKey,
        unit: LocalizedStringKey,
        text: Binding<String>,
        field: CalculatorField
    ) -> some View {
        let invalid = invalidFields.contains(field)
        return VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(title)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
            HStack(spacing: Theme.Space.unit) {
                TextField("", text: text)
                    .typeRole(.body)
                    .keyboardType(.decimalPad)
                    .monospacedDigit()
                    .foregroundStyle(invalid ? Color.danger : Color.ink)
                    .accessibilityLabel(title)
                Text(unit)
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            .padding(.horizontal, Theme.Space.row)
            .padding(.vertical, Theme.Space.row)
            .background(Color.paper, in: RoundedRectangle(cornerRadius: Theme.Radius.chip))
            .overlay {
                RoundedRectangle(cornerRadius: Theme.Radius.chip)
                    .strokeBorder(invalid ? Color.danger : Color.clear, lineWidth: Theme.Size.cardStroke)
            }
        }
    }

    @ViewBuilder private var results: some View {
        if let result {
            switch result {
            case .invalid:
                Text("Bitte die markierten Werte prüfen.")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.danger)
            case .ok(let bmi, let bodyFat, let ffmi, let normalized, let wilks, let dots):
                VStack(spacing: Theme.Space.row) {
                    resultRow("BMI", Self.display(bmi))
                    resultRow("Körperfett", "\(Self.display(bodyFat)) %")
                    resultRow("FFMI", Self.display(ffmi))
                    resultRow("FFMI normalisiert", Self.display(normalized))
                    resultRow("Wilks", Self.display(wilks))
                    resultRow("DOTS", Self.display(dots))
                }
            }
        } else {
            Text("Alle Felder ausfüllen für ein Ergebnis.")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkTertiary)
        }
    }

    private func resultRow(_ label: LocalizedStringKey, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(label)
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            Spacer(minLength: Theme.Space.row)
            Text(value)
                .typeRole(.body)
                .monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }

    private var inputs: CalculatorInputs? {
        guard let weight = Self.number(weightText), let height = Self.number(heightText),
              let age = Self.number(ageText), let lift = Self.number(liftText)
        else { return nil }
        return CalculatorInputs(
            sex: sex, ageYears: age, bodyWeightKg: weight, heightCm: height, liftKg: lift
        )
    }

    private var result: CalculatorResult? {
        inputs.map(Calculators.result)
    }

    private var invalidFields: Set<CalculatorField> {
        guard let result, case .invalid(let fields) = result else { return [] }
        return Set(fields)
    }

    /// A comma or a dot, no grouping; the fields are typed on a decimal keypad.
    private static func number(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        guard !trimmed.isEmpty, trimmed != "." else { return nil }
        return Double(trimmed)
    }

    private static func text(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)).grouping(.never).locale(.current))
    }

    private static func display(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(1)).locale(.current))
    }
}
