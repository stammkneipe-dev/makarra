import SwiftUI

struct GymWeightsView: View {
    let app: LoginState
    @Binding var draft: GymDraft
    @State private var choosing: EquipmentId?
    @State private var editing: GymWeights?

    var body: some View {
        List {
            if draft.rangedSelection.isEmpty {
                Section {
                    Text("Wähle Kurzhanteln, Kettlebells, Kabelzüge oder Maschinen aus.")
                        .foregroundStyle(Color.inkSecondary)
                    NavigationLink(value: GymPage.equipment) {
                        Label("Ausstattung", systemImage: "dumbbell")
                    }
                    .accessibilityIdentifier("gym.chooseEquipment")
                }
                .listRowBackground(Color.surface)
            } else {
                ForEach(draft.rangedSelection) { id in
                    equipment(id)
                }
            }
            Section {
                Text("Langhantel, SZ-Stange und Trap Bar nutzen die Hantelscheiben in den Einstellungen.")
                    .font(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
            .listRowBackground(Color.clear)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Gewichte")
        .sheet(item: $choosing) { id in
            ExercisePicker(app: app, respectsGym: false) { exercise in
                choosing = nil
                editing = draft.overrides(for: id).first { $0.exerciseId == exercise.id }
                    ?? draft.suggestion(for: id, exercise: exercise.id)
            }
        }
        .sheet(item: $editing) { entry in
            GymRangeEditor(entry: entry, title: title(entry)) { updated in
                draft.apply(updated)
            }
        }
    }

    private func equipment(_ id: EquipmentId) -> some View {
        let base = draft.equipmentRanges(id)
        let entry = base ?? draft.suggestion(for: id)
        return Section {
            rangeRow(entry, suggested: base == nil)
            if base == nil {
                Button("Vorschlag übernehmen", systemImage: "checkmark") { draft.apply(entry) }
                    .accessibilityIdentifier("gym.accept.\(id.rawValue)")
            } else {
                Button("Bereiche zurücksetzen", role: .destructive) { draft.remove(entry) }
            }
            ForEach(draft.overrides(for: id)) { override in
                rangeRow(override, suggested: false)
                Button("Für diese Übung entfernen", role: .destructive) { draft.remove(override) }
                    .accessibilityHint(title(override))
                    .accessibilityIdentifier("gym.removeOverride.\(id.rawValue)")
            }
            Button("Für eine Übung", systemImage: "plus") { choosing = id }
                .accessibilityHint(Text(id.label))
                .accessibilityIdentifier("gym.override.\(id.rawValue)")
        } header: {
            Text(id.label)
        }
        .listRowBackground(Color.surface)
    }

    private func rangeRow(_ entry: GymWeights, suggested: Bool) -> some View {
        Button { editing = entry } label: {
            HStack(spacing: Theme.Space.row) {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    if entry.exerciseId != nil {
                        Text(title(entry)).font(.headline).foregroundStyle(Color.ink)
                    }
                    if suggested {
                        Label("Vorschlag", systemImage: "lightbulb")
                            .foregroundStyle(Color.kraftInk)
                    } else if draft.isSaved(entry) {
                        Label("Gespeichert", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(Color.kraftInk)
                    } else {
                        Label("Noch nicht gespeichert", systemImage: "pencil")
                            .foregroundStyle(Color.inkSecondary)
                    }
                    Text(entry.ranges.map(\.caption).joined(separator: "\n"))
                        .font(.body.monospacedDigit())
                        .lineSpacing(Theme.Space.unit)
                        .foregroundStyle(Color.ink)
                }
                .font(.subheadline.weight(.semibold))
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Image(systemName: "pencil")
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityHidden(true)
            }
            .padding(.vertical, Theme.Space.row)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityHint(Text("Bearbeiten"))
        .accessibilityIdentifier("gym.weights.\(entry.equipment.rawValue).\(entry.exerciseId ?? "base")")
    }

    private func title(_ entry: GymWeights) -> String {
        guard let id = entry.exerciseId else { return String(localized: entry.equipment.label) }
        return app.exerciseCatalog.exercise(id: id)?.displayName ?? id
    }
}

private extension WeightRange {
    var caption: String {
        let format = FloatingPointFormatStyle<Double>.number.precision(.fractionLength(0...16))
        return String(localized: "\(minKg.formatted(format))–\(maxKg.formatted(format)) kg · Schritt \(stepKg.formatted(format)) kg")
    }
}