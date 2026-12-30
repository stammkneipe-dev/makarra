import SwiftUI

struct GymEquipmentView: View {
    @Binding var draft: GymDraft
    @State private var query = ""

    var body: some View {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let matches = EquipmentId.allCases.filter { term.isEmpty || String(localized: $0.label).localizedStandardContains(term) }
        List {
            Section {
                if draft.selected.isEmpty {
                    Text("Nur einschalten, was es dort gibt. Ohne Auswahl wird nichts gefiltert.")
                        .foregroundStyle(Color.inkSecondary)
                } else {
                    Label("Ausgewählt: \(draft.selected.count)", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.kraftInk)
                }
            }
            .listRowBackground(Color.surface)
            if matches.isEmpty {
                ContentUnavailableView.search(text: term)
                    .listRowBackground(Color.clear)
            }
            ForEach(EquipmentGroup.allCases) { group in
                let visible = matches.filter { $0.group == group }
                if !visible.isEmpty {
                    Section {
                        ForEach(visible) { id in
                            equipmentRow(id)
                        }
                    } header: {
                        ViewThatFits(in: .horizontal) {
                            HStack {
                                Text(group.label).fixedSize()
                                Spacer(minLength: Theme.Space.row)
                                groupActions(group, enabled: term.isEmpty)
                            }
                            VStack(alignment: .leading) {
                                Text(group.label)
                                groupActions(group, enabled: term.isEmpty)
                            }
                        }
                    }
                    .listRowBackground(Color.surface)
                }
            }
            if term.isEmpty {
                Section {
                    Text("Langhantel, SZ-Stange und Trap Bar nutzen die Hantelscheiben in den Einstellungen.")
                        .font(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
                .listRowBackground(Color.clear)
            }
        }
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Gerät suchen")
        .scrollDismissesKeyboard(.interactively)
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Ausstattung")
    }

    @ViewBuilder
    private func groupActions(_ group: EquipmentGroup, enabled: Bool) -> some View {
        if enabled {
            HStack(spacing: Theme.Space.row) {
                Button { draft.setGroup(group, on: true) } label: {
                    Text("Alle").frame(minWidth: 44, minHeight: 44)
                }
                .disabled(group.ids.allSatisfy(draft.selected.contains))
                Button { draft.setGroup(group, on: false) } label: {
                    Text("Keine").frame(minWidth: 44, minHeight: 44)
                }
                .disabled(draft.selected.isDisjoint(with: group.ids))
            }
            .fixedSize(horizontal: true, vertical: false)
            .buttonStyle(.borderless)
            .accessibilityHint(Text(group.label))
        }
    }

    private func equipmentRow(_ id: EquipmentId) -> some View {
        let selected = draft.selected.contains(id)
        return Button { draft.toggle(id) } label: {
            HStack(spacing: Theme.Space.cardGap) {
                Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(selected ? Color.kraftInk : Color.inkTertiary)
                    .font(.title3)
                    .accessibilityHidden(true)
                Text(id.label)
                    .fontWeight(selected ? .semibold : .regular)
                    .foregroundStyle(Color.ink)
            }
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier("gym.equipment.\(id.rawValue)")
    }
}