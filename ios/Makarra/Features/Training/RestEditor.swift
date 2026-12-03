import SwiftUI

/// "Pause ändern" for one exercise in the live workout: the rest after each open work set.
struct RestEditor: View {
    let name: String
    let save: (Int) -> Void
    @State private var seconds: Int
    @Environment(\.dismiss) private var dismiss

    init(name: String, initial: Int, save: @escaping (Int) -> Void) {
        self.name = name
        self.save = save
        _seconds = State(initialValue: initial)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Stepper(value: $seconds, in: PlanItem.restRange, step: PlanItem.restStep) {
                        LabeledContent("Pause", value: RestPreference.label(seconds))
                            .monospacedDigit()
                    }
                } footer: {
                    Text("Gilt für die offenen Arbeitssätze dieser Übung. Aufwärmsätze behalten ihre Pause.")
                }
            }
            .navigationTitle(name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) {
                        save(seconds)
                        dismiss()
                    }
                }
            }
        }
    }
}
