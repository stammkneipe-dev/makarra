import SwiftUI

struct GymStudioEditor: View {
    let app: LoginState
    let gym: Gym?
    let page: GymPage
    @Environment(\.dismiss) private var dismiss
    @State private var draft: GymDraft
    @State private var error: String?
    @State private var saving = false
    @FocusState private var naming: Bool

    init(app: LoginState, gym: Gym?, page: GymPage) {
        self.app = app
        self.gym = gym
        self.page = page
        _draft = State(initialValue: GymDraft(gym: gym))
    }

    var body: some View {
        NavigationStack {
            content(page)
                .navigationDestination(for: GymPage.self) { destination in
                    content(destination).navigationBarTitleDisplayMode(.inline)
                }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Speichern", systemImage: "checkmark") { save() }
                            .disabled(!draft.canSave)
                            .accessibilityIdentifier("gym.save")
                    }
                }
        }
        .safeAreaInset(edge: .bottom) {
            if let issue = draft.issue {
                Text(issue)
                    .font(.callout)
                    .foregroundStyle(Color.danger)
                    .padding()
                    .frame(maxWidth: .infinity)
                    .background(Color.surface)
            }
        }
        .disabled(saving)
        .overlay { if saving { ProgressView() } }
        .interactiveDismissDisabled(saving || draft != GymDraft(gym: gym))
        .alert("Fehler", item: $error) { _ in
            Button("OK", role: .cancel) {}
        } message: { message in
            Text(message)
        }
        .task {
            if page == .rename { naming = true }
            if page != .rename && page != .equipment { await app.exerciseCatalog.load(using: app) }
        }
    }

    @ViewBuilder
    private func content(_ page: GymPage) -> some View {
        switch page {
        case .overview, .rename:
            overview
        case .equipment:
            GymEquipmentView(draft: $draft)
        case .weights:
            GymWeightsView(app: app, draft: $draft)
        case .exercises:
            GymExerciseRulesView(app: app, rules: $draft.rules)
        }
    }

    private var overview: some View {
        Form {
            Section("Name") {
                TextField("Studio oder Zuhause", text: $draft.name)
                    .focused($naming)
                    .accessibilityIdentifier("gym.name")
            }
            .listRowBackground(Color.surface)
            if page == .overview {
                Section {
                    ForEach(GymPage.shortcuts) { shortcut in
                        NavigationLink(value: shortcut) {
                            GymShortcut(page: shortcut, detail: shortcut.summary(draft)) { EmptyView() }
                        }
                        .accessibilityIdentifier("gym.\(shortcut.rawValue)")
                    }
                } footer: {
                    Text("Erlaubt zeigt eine Übung auch ohne Gerät. Ausgeblendet versteckt sie überall in diesem Studio.")
                }
                .listRowBackground(Color.surface)
            }
            if page == .overview && (!draft.rules.allow.isEmpty || !draft.rules.deny.isEmpty) {
                Section("Übungen") {
                    ForEach(draft.rules.allow + draft.rules.deny, id: \.self) { id in
                        LabeledContent(app.exerciseCatalog.exercise(id: id)?.displayName ?? id) {
                            Text(draft.rules.state(of: id).label)
                        }
                        .accessibilityIdentifier("gym.rule.\(id)")
                    }
                }
                .listRowBackground(Color.surface)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle(gym == nil ? Text("Neues Studio") : Text(page.title))
    }

    private func save() {
        guard draft.canSave, !saving else { return }
        saving = true
        Task {
            defer { saving = false }
            let result: APIError?
            if let gym {
                result = await app.gymStore.update(id: gym.id, draft, using: app)
            } else {
                result = await app.gymStore.create(draft, using: app)
            }
            if case .conflict = result {
                error = String(localized: "Dieser Studioname ist schon vergeben.")
            } else if let result {
                error = result.userMessage
            } else {
                dismiss()
            }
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
            .pickerStyle(.menu)
            .listRowBackground(Color.surface)
            Section {
                ForEach(rows) { exercise in
                    ruleRow(exercise)
                }
            } footer: {
                Text("Erlaubt zeigt eine Übung auch ohne Gerät. Ausgeblendet versteckt sie überall in diesem Studio.")
            }
            .listRowBackground(Color.surface)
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
        Picker(selection: binding(exercise.id)) {
            Text("Standard").tag(ExerciseRule.standard)
            Text("Erlauben").tag(ExerciseRule.allowed)
            Text("Ausblenden").tag(ExerciseRule.denied)
        } label: {
            Text(exercise.displayName)
                .foregroundStyle(Color.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
        .pickerStyle(.menu)
        .accessibilityIdentifier("gym.exercise.\(exercise.id)")
        .accessibilityValue(Text(rules.state(of: exercise.id).label))
    }

    private func binding(_ id: String) -> Binding<ExerciseRule> {
        Binding(get: { rules.state(of: id) }, set: { rules.set(id, to: $0) })
    }
}
