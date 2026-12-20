import SwiftUI

/// Name, equipment, weight ladders and exercise rules of one studio (ADR-038).
struct GymStudioEditor: View {
    let app: LoginState
    let gym: Gym?
    @Environment(\.dismiss) private var dismiss
    @State private var draft: GymDraft
    @State private var error: String?
    @State private var saving = false
    @State private var overrideEquipment: EquipmentId?

    init(app: LoginState, gym: Gym?) {
        self.app = app
        self.gym = gym
        _draft = State(initialValue: GymDraft(gym: gym))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Name") {
                    TextField("Studio oder Zuhause", text: $draft.name)
                        .accessibilityIdentifier("gym.name")
                }
                equipmentSections
                if !draft.rangedSelection.isEmpty { weightSections }
                exerciseSection
                if let error {
                    Section {
                        Text(error).foregroundStyle(Color.danger)
                    }
                }
            }
            .navigationTitle(gym == nil ? "Neues Studio" : "Studio bearbeiten")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Speichern") { save() }
                        .disabled(saving || trimmedName.isEmpty)
                        .accessibilityIdentifier("gym.save")
                }
            }
            .sheet(item: $overrideEquipment) { equipment in
                ExercisePicker(app: app, respectsGym: false) { exercise in
                    draft.addOverride(equipment: equipment, exerciseId: exercise.id)
                    overrideEquipment = nil
                }
            }
            .task { await app.exerciseCatalog.load(using: app) }
        }
    }

    private var trimmedName: String {
        draft.name.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    @ViewBuilder
    private var equipmentSections: some View {
        Section {
            Text("Nur einschalten, was es dort gibt. Ohne Auswahl wird nichts gefiltert.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        } header: {
            Text("Ausstattung")
        }
        ForEach(EquipmentGroup.allCases) { group in
            Section {
                ForEach(group.ids) { id in
                    Button { draft.toggle(id) } label: { equipmentRow(id) }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("gym.equipment.\(id.rawValue)")
                }
            } header: {
                HStack {
                    Text(group.label)
                    Spacer()
                    Button("Alle") { draft.setGroup(group, on: true) }
                        .buttonStyle(.borderless)
                    Button("Keine") { draft.setGroup(group, on: false) }
                        .buttonStyle(.borderless)
                }
            }
        }
        Section {
            Text("Langhantel, SZ-Stange und Trap Bar nutzen die Hantelscheiben in den Einstellungen.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
    }

    private func equipmentRow(_ id: EquipmentId) -> some View {
        let selected = draft.selected.contains(id)
        return HStack {
            Text(id.label)
                .typeRole(.body)
                .foregroundStyle(selected ? Color.kraft : Color.ink)
            Spacer(minLength: Theme.Space.row)
            if selected {
                Image(systemName: "checkmark")
                    .fontWeight(.semibold)
                    .foregroundStyle(Color.kraft)
                    .accessibilityHidden(true)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(.rect)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    @ViewBuilder
    private var weightSections: some View {
        Section {
            Text("Mehrere Bereiche pro Gerät. Langhantel bleibt bei den Scheiben.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        } header: {
            Text("Verfügbare Gewichte")
        }
        .accessibilityIdentifier("gym.weights")
        ForEach(draft.rangedSelection) { id in
            if let entry = draft.equipmentRanges(id) {
                weightBlock(entry, title: Text(id.label))
            }
            ForEach(draft.overrides(for: id)) { override in
                weightBlock(override, title: Text(verbatim: overrideTitle(override)))
            }
            Section {
                Button("Für eine Übung") { overrideEquipment = id }
                    .accessibilityIdentifier("gym.override.\(id.rawValue)")
            }
        }
    }

    private func overrideTitle(_ entry: WeightDraft) -> String {
        let equipment = String(localized: entry.equipment.label)
        let name = app.exerciseCatalog.exercise(id: entry.exerciseId ?? "")?.displayName ?? entry.exerciseId ?? ""
        return "\(equipment): \(name)"
    }

    private func weightBlock(_ entry: WeightDraft, title: Text) -> some View {
        Section {
            ForEach(entry.ranges) { range in
                rangeRow(entry: entry, range: range)
            }
            Button("Bereich hinzufügen") { draft.addRange(to: entry.id) }
                .disabled(entry.ranges.count >= WeightRangeRules.maxRanges)
            if entry.exerciseId != nil {
                Button("Für diese Übung entfernen", role: .destructive) { draft.removeOverride(entry.id) }
            }
        } header: {
            title
        }
        .accessibilityIdentifier("gym.weights.\(entry.equipment.rawValue)")
    }

    private func rangeRow(entry: WeightDraft, range: EditableRange) -> some View {
        HStack {
            boundField("Von", entry: entry, range: range, keyPath: \.minKg)
            boundField("Bis", entry: entry, range: range, keyPath: \.maxKg)
            boundField("Schritt", entry: entry, range: range, keyPath: \.stepKg)
            Button { draft.removeRange(range.id, from: entry.id) } label: {
                Image(systemName: "minus.circle")
                    .foregroundStyle(Color.danger)
            }
            .buttonStyle(.borderless)
            .disabled(entry.ranges.count == 1 && entry.exerciseId == nil)
            .accessibilityLabel(Text("Bereich entfernen"))
        }
    }

    private func boundField(_ title: LocalizedStringResource, entry: WeightDraft, range: EditableRange, keyPath: WritableKeyPath<EditableRange, Double>) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(title).typeRole(.caption).foregroundStyle(Color.inkTertiary)
            TextField(title, value: rangeValue(entry: entry, range: range, keyPath: keyPath), format: .number.grouping(.never))
                .keyboardType(.decimalPad)
                .typeRole(.body)
        }
    }

    private func rangeValue(entry: WeightDraft, range: EditableRange, keyPath: WritableKeyPath<EditableRange, Double>) -> Binding<Double> {
        Binding(
            get: { draft.weights.first { $0.id == entry.id }?.ranges.first { $0.id == range.id }?[keyPath: keyPath] ?? range[keyPath: keyPath] },
            set: { newValue in
                guard let entryIndex = draft.weights.firstIndex(where: { $0.id == entry.id }),
                      let rangeIndex = draft.weights[entryIndex].ranges.firstIndex(where: { $0.id == range.id }) else { return }
                draft.weights[entryIndex].ranges[rangeIndex][keyPath: keyPath] = newValue
            }
        )
    }

    private var exerciseSection: some View {
        Section {
            NavigationLink {
                GymExerciseRulesView(app: app, rules: $draft.rules)
            } label: {
                LabeledContent("Übungen", value: ruleSummary)
            }
            .accessibilityIdentifier("gym.exercises")
            if !draft.rules.allow.isEmpty {
                ruleList(draft.rules.allow, state: .allowed)
            }
            if !draft.rules.deny.isEmpty {
                ruleList(draft.rules.deny, state: .denied)
            }
        } header: {
            Text("Übungen")
        } footer: {
            Text("Erlaubt zeigt eine Übung auch ohne Gerät. Ausgeblendet versteckt sie überall in diesem Studio.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
    }

    private var ruleSummary: String {
        let allowed = draft.rules.allow.count
        let denied = draft.rules.deny.count
        if allowed == 0, denied == 0 { return String(localized: "Standard") }
        return String(localized: "\(allowed) erlaubt, \(denied) ausgeblendet")
    }

    private func ruleList(_ ids: [String], state: ExerciseRule) -> some View {
        ForEach(ids, id: \.self) { id in
            HStack {
                Text(exerciseName(id))
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                Spacer()
                Text(state.label)
                    .typeRole(.caption)
                    .foregroundStyle(state == .denied ? Color.danger : Color.kraft)
            }
            .accessibilityIdentifier("gym.rule.\(id)")
        }
    }

    private func exerciseName(_ id: String) -> String {
        app.exerciseCatalog.exercise(id: id)?.displayName ?? id
    }

    private func save() {
        if let issue = draft.saveIssue {
            error = WeightRangeRules.message(issue)
            return
        }
        saving = true
        error = nil
        Task {
            let result: APIError?
            if let gym {
                result = await app.gymStore.update(id: gym.id, draft, using: app)
            } else {
                result = await app.gymStore.create(draft, using: app)
            }
            saving = false
            if let result { error = result.userMessage } else { dismiss() }
        }
    }
}

extension EquipmentId: Identifiable {
    var id: Self { self }
}

/// Search plus allow/deny. Allow and deny never both hold an id.
struct GymExerciseRulesView: View {
    let app: LoginState
    @Binding var rules: ExerciseRules
    @State private var query = ""
    @State private var shown: RuleFilter = .all

    private enum RuleFilter: String, CaseIterable, Identifiable, Hashable {
        case all, allowed, denied
        var id: Self { self }
        var label: LocalizedStringResource {
            switch self {
            case .all: LocalizedStringResource("Alle")
            case .allowed: LocalizedStringResource("exercise.rule.allowed", defaultValue: "Erlaubt")
            case .denied: LocalizedStringResource("exercise.rule.denied", defaultValue: "Ausgeblendet")
            }
        }
    }

    var body: some View {
        List {
            Picker("Anzeige", selection: $shown) {
                ForEach(RuleFilter.allCases) { filter in
                    Text(filter.label).tag(filter)
                }
            }
            .pickerStyle(.segmented)
            .listRowBackground(Color.clear)
            ForEach(rows) { exercise in
                ruleRow(exercise)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Übungen")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, prompt: "Übung suchen")
        .task { await app.exerciseCatalog.load(using: app) }
    }

    private var rows: [ExerciseSummary] {
        let searched = ExerciseSearch.filter(app.exerciseCatalog.attachable, query: query)
        switch shown {
        case .all: return searched
        case .allowed: return searched.filter { rules.state(of: $0.id) == .allowed }
        case .denied: return searched.filter { rules.state(of: $0.id) == .denied }
        }
    }

    private func ruleRow(_ exercise: ExerciseSummary) -> some View {
        let state = rules.state(of: exercise.id)
        return VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text(exercise.displayName)
                        .typeRole(.body)
                        .foregroundStyle(Color.ink)
                    Text(state.label)
                        .typeRole(.caption)
                        .foregroundStyle(stateColor(state))
                }
                Spacer()
            }
            Picker(exercise.displayName, selection: binding(exercise.id)) {
                Text("Standard").tag(ExerciseRule.standard)
                Text("Erlauben").tag(ExerciseRule.allowed)
                Text("Ausblenden").tag(ExerciseRule.denied)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("gym.exercise.\(exercise.id)")
        .accessibilityValue(Text(state.label))
    }

    private func binding(_ id: String) -> Binding<ExerciseRule> {
        Binding(get: { rules.state(of: id) }, set: { rules.set(id, to: $0) })
    }

    private func stateColor(_ state: ExerciseRule) -> Color {
        switch state {
        case .standard: Color.inkTertiary
        case .allowed: Color.kraft
        case .denied: Color.danger
        }
    }
}
