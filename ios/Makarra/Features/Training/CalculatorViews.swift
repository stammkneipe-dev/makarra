import SwiftUI

struct CalculatorSection: View {
    let best: ExerciseProgress?
    @Environment(\.dynamicTypeSize) private var size
    @State private var presented = false
    @State private var draft = CalculatorDraft()

    var body: some View {
        Section("Rechner") {
            Button {
                presented = true
            } label: {
                HStack(spacing: Theme.Space.cardGap) {
                    if !size.isAccessibilitySize {
                        Image(systemName: "function")
                            .font(.title2.bold())
                            .foregroundStyle(Color.kraftInk)
                            .padding(Theme.Space.row)
                            .background(Color.kraftSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.control))
                            .accessibilityHidden(true)
                    }
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        Text("Kraft und Körperwerte")
                            .typeRole(.body).bold()
                        Text("Wilks, DOTS, Körperfett, FFMI und BMI")
                            .typeRole(.footnote)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if !size.isAccessibilitySize {
                        Image(systemName: "chevron.right").accessibilityHidden(true)
                    }
                }
                .foregroundStyle(Color.ink)
                .padding(.vertical, Theme.Space.row)
            }
            .accessibilityIdentifier("calculator.open")
            .sheet(isPresented: $presented) {
                CalculatorSheet(best: best, draft: $draft)
            }
        }
        .listRowBackground(Color.surface)
    }
}

private struct CalculatorDraft {
    var sex = CalculatorSex.male
    var weight = ""
    var height = ""
    var age = ""
    // nil follows the latest e1RM. An empty string is a deliberate edit.
    var lift: String?
}

private struct CalculatorSheet: View {
    let best: ExerciseProgress?
    @Binding var draft: CalculatorDraft
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var size
    @FocusState private var focus: CalculatorField?
    @Namespace private var labels

    private var lift: Binding<String> {
        Binding(
            get: { draft.lift ?? best?.lastE1rmKg.map { KraftStats.kilograms($0) } ?? "" },
            set: { draft.lift = $0 }
        )
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.Space.cardPad) {
                    inputs
                    CalculatorResults(
                        sex: draft.sex,
                        weight: CalculatorField.bodyWeightKg.value(draft.weight),
                        lift: CalculatorField.liftKg.value(lift.wrappedValue),
                        height: CalculatorField.heightCm.value(draft.height),
                        age: CalculatorField.ageYears.value(draft.age)
                    )
                }
                .padding(Theme.Space.cardPad)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Color.paper)
            .navigationTitle("Rechner")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) {
                        if focus == nil { dismiss() } else { focus = nil }
                    }
                    .accessibilityIdentifier("calculator.done")
                }
            }
        }
        .foregroundStyle(Color.ink)
        .tint(Color.kraftInk)
    }

    private var inputs: some View {
        let pair = size >= .xxLarge
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.row))
            : AnyLayout(HStackLayout(alignment: .top, spacing: Theme.Space.cardGap))
        return VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            if size >= .xxLarge {
                sexPicker.pickerStyle(.menu)
            } else {
                sexPicker.pickerStyle(.segmented)
            }
            pair {
                field("Gewicht", unit: "kg", text: $draft.weight, field: .bodyWeightKg)
                field("Leistung", unit: "kg", text: lift, field: .liftKg)
            }
            if let best, let kg = best.lastE1rmKg {
                let source = [String(localized: "Bestes e1RM"), best.displayName, KraftStats.e1rmText(kg)].joined(separator: " · ")
                if draft.lift == nil {
                    Text(source).typeRole(.footnote).foregroundStyle(Color.inkSecondary)
                } else {
                    Button {
                        draft.lift = nil
                        focus = nil
                    } label: {
                        Label(String(localized: "e1RM übernehmen") + ": " + source, systemImage: "arrow.uturn.backward")
                            .typeRole(.footnote)
                            .frame(minHeight: 44)
                    }
                }
            }
            pair {
                field("Größe", unit: "cm", text: $draft.height, field: .heightCm)
                field("Alter", unit: "Jahre", text: $draft.age, field: .ageYears)
            }
        }
        .padding(Theme.Space.cardPad)
        .background(Color.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card))
    }

    private var sexPicker: some View {
        Picker("Geschlecht", selection: $draft.sex) {
            Text("Männlich").tag(CalculatorSex.male)
            Text("Weiblich").tag(CalculatorSex.female)
        }
    }

    private func field(
        _ title: LocalizedStringKey,
        unit: LocalizedStringKey,
        text: Binding<String>,
        field: CalculatorField
    ) -> some View {
        let invalid = !text.wrappedValue.isEmpty && field.value(text.wrappedValue) == nil
        let range = "\(Int(field.range.lowerBound))–\(Int(field.range.upperBound))"
        let outline = invalid ? Color.danger : (focus == field ? Color.kraftInk : Color.inkTertiary)
        return VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(title)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityLabeledPair(role: .label, id: field, in: labels)
            HStack(spacing: Theme.Space.unit) {
                TextField(title, text: text, prompt: Text(verbatim: range).foregroundStyle(Color.inkSecondary))
                    .keyboardType(.decimalPad)
                    .monospacedDigit()
                    .focused($focus, equals: field)
                    .accessibilityLabel(title)
                    .accessibilityLabeledPair(role: .content, id: field, in: labels)
                    .accessibilityHint(Text("\(range) \(Text(unit))"))
                Text(unit)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
            .padding(.horizontal, Theme.Space.row)
            .padding(.vertical, Theme.Space.row)
            .frame(minHeight: 44)
            .background(Color.paper, in: RoundedRectangle(cornerRadius: Theme.Radius.chip))
            .overlay {
                RoundedRectangle(cornerRadius: Theme.Radius.chip)
                    .strokeBorder(outline, lineWidth: invalid || focus == field ? 2 : 1)
            }
            if invalid {
                Label(range, systemImage: "exclamationmark.circle")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.danger)
            }
        }
    }
}

private extension CalculatorField {
    var range: ClosedRange<Double> {
        switch self {
        case .bodyWeightKg: Calculators.bodyWeightRange
        case .heightCm: Calculators.heightRange
        case .ageYears: Calculators.ageRange
        case .liftKg: Calculators.liftRange
        }
    }

    func value(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        guard let number = Double(trimmed), range.contains(number) else { return nil }
        return number
    }
}
