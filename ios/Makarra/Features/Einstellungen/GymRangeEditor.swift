import SwiftUI

struct GymRangeEditor: View {
    let entry: GymWeights
    let title: String
    let apply: (GymWeights) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var inputs: [GymRangeInput]

    init(entry: GymWeights, title: String, apply: @escaping (GymWeights) -> Void) {
        self.entry = entry
        self.title = title
        self.apply = apply
        _inputs = State(initialValue: entry.ranges.map { GymRangeInput($0, locale: .current) })
    }

    var body: some View {
        NavigationStack {
            Form {
                ForEach($inputs) { $input in
                    let number = (inputs.firstIndex { $0.id == input.id } ?? 0) + 1
                    Section {
                        let layout = typeSize.isAccessibilitySize
                            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.row))
                            : AnyLayout(HStackLayout(alignment: .top, spacing: Theme.Space.cardGap))
                        layout {
                            field("Von", value: $input.lower)
                            field("Bis", value: $input.upper)
                            field("Schritt", value: $input.step)
                        }
                        .padding(.vertical, Theme.Space.unit)
                        if let issue = input.issue {
                            Label(issue, systemImage: "exclamationmark.circle")
                                .font(.callout)
                                .foregroundStyle(Color.danger)
                        }
                        if inputs.count > 1 {
                            Button("Bereich entfernen", systemImage: "minus.circle", role: .destructive) {
                                inputs.removeAll { $0.id == input.id }
                            }
                            .accessibilityHint("Bereich \(number) (kg)")
                        }
                    } header: {
                        Text("Bereich \(number) (kg)")
                    }
                    .listRowBackground(Color.surface)
                }
                if inputs.count < WeightRangeRules.maxRanges {
                    Button("Bereich hinzufügen", systemImage: "plus") {
                        let last = inputs.last?.parsed
                        let start = last?.maxKg ?? 0
                        let next = WeightRange(minKg: start, maxKg: start, stepKg: last?.stepKg ?? 1)
                        inputs.append(GymRangeInput(next, locale: .current))
                    }
                    .disabled(!valid)
                    .listRowBackground(Color.surface)
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Übernehmen", systemImage: "checkmark") {
                        guard valid else { return }
                        var updated = entry
                        updated.ranges = inputs.compactMap(\.parsed)
                        apply(updated)
                        dismiss()
                    }
                    .disabled(!valid)
                    .accessibilityIdentifier("gym.apply")
                }
            }
        }
    }

    private var valid: Bool {
        (1...WeightRangeRules.maxRanges).contains(inputs.count) && inputs.allSatisfy { $0.issue == nil }
    }

    private func field(_ label: LocalizedStringResource, value: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(label).font(.subheadline).foregroundStyle(Color.inkSecondary)
            TextField(label, text: value)
                .textFieldStyle(.roundedBorder)
                .keyboardType(.decimalPad)
                .monospacedDigit()
                .frame(minHeight: 44)
        }
    }
}