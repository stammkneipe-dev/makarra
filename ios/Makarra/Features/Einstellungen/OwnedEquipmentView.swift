import SwiftUI

/// "Meine Ausstattung" (ADR-037): what the user trains with. Stored on this device only.
struct OwnedEquipmentView: View {
    @AppStorage(EquipmentPreference.key) private var raw = EquipmentPreference.unsetRaw

    var body: some View {
        let choice = EquipmentPreference.choice(raw: raw)
        List {
            Section {
                ForEach(OwnedEquipment.allCases) { item in
                    let chosen = choice.contains(item)
                    Button { raw = EquipmentPreference.raw(choice.toggling(item)) } label: {
                        HStack {
                            Text(item.label)
                                .typeRole(.body)
                                .foregroundStyle(Color.ink)
                            Spacer()
                            Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                                .foregroundStyle(chosen ? Color.kraftFill : Color.inkTertiary)
                                .accessibilityHidden(true)
                        }
                        .contentShape(.rect)
                    }
                    .accessibilityAddTraits(chosen ? [.isSelected] : [])
                }
            } footer: {
                Text(choice == .unset
                    ? "Noch nichts gewählt: Du siehst alle Pläne und Trainings."
                    : "Körpergewicht geht immer. Ohne Auswahl siehst du nur Pläne und Trainings ohne Geräte.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Meine Ausstattung")
    }
}
