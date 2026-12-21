import SwiftUI

/// Steps 2 and 3 of the planning sheet: the exercise list, then "Wann".
struct PlanEditor: View {
    let planning: PlanningModel
    @Binding var draft: PlanDraft
    let save: () -> Void
    /// Off while an existing plan's exercises are edited: its day changes through the move action.
    var showsTiming = true
    /// The navigation title; the planning sheet leaves it empty for "Training planen".
    var heading: String?
    var chooseSource: (() -> Void)?
    @State private var picking = false
    @State private var editing: EditedItem?

    /// The item whose sets are open; the sheet looks it up in the draft by id.
    struct EditedItem: Identifiable {
        let id: PlanItem.ID
    }

    var body: some View {
        List {
            Section("Titel") {
                TextField("Titel", text: $draft.title)
                    .textInputAutocapitalization(.sentences)
            }
            .listRowBackground(Color.surface)
            Section {
                ForEach(draft.items) { item in
                    Button { editing = EditedItem(id: item.id) } label: { ItemRow(item: item, letter: draft.letter(of: item)) }
                        .swipeActions(edge: .leading) { linkButton(item) }
                        .contextMenu {
                            linkButton(item)
                            moveButtons(item)
                        }
                        .accessibilityActions {
                            linkButton(item)
                            moveButtons(item)
                        }
                }
                .onMove { draft.moveItems(from: $0, to: $1) }
                .onDelete { draft.items.remove(atOffsets: $0) }
                Button { picking = true } label: { Label("Übung hinzufügen", systemImage: "plus") }
                if let chooseSource, draft.items.isEmpty, draft.timing == .date, draft.date == planning.today {
                    Button("Vorlagen", systemImage: "list.bullet.rectangle", action: chooseSource)
                }
            } header: {
                Text("Übungen")
            } footer: {
                if draft.items.isEmpty { Text("Füge mindestens eine Übung hinzu.") }
            }
            .listRowBackground(Color.surface)
            if showsTiming { PlanTimingSection(draft: $draft) }
        }
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .environment(\.editMode, .constant(.active))
        .navigationTitle(heading.map { Text($0) } ?? Text("Training planen"))
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Sichern", systemImage: "checkmark", role: .confirm, action: save)
                    .disabled(!draft.canSave || planning.saving)
            }
        }
        .sheet(isPresented: $picking) {
            ExercisePicker(app: planning.app) { draft.items.append(PlanItem(exercise: $0)) }
        }
        .sheet(item: $editing) { edited in
            if let index = draft.items.firstIndex(where: { $0.id == edited.id }) {
                PlanItemEditor(item: $draft.items[index], app: planning.app)
                    .presentationDetents([.medium])
            }
        }
    }
}

extension PlanEditor {
    /// "Supersatz auflösen" in a group, else "Mit nächster Übung verbinden" when allowed (ADR-012).
    @ViewBuilder private func linkButton(_ item: PlanItem) -> some View {
        if draft.letter(of: item) != nil {
            Button("Supersatz auflösen", systemImage: "link.badge.minus") { draft.unlink(item) }
                .tint(Color.inkSecondary)
        } else if draft.canLink(item) {
            Button("Mit nächster Übung verbinden", systemImage: "link") { draft.link(item) }
                .tint(Color.kraftInk)
        }
    }
}

extension PlanEditor {
    /// "An den Anfang", "Nach oben", "Nach unten" where the item can go (issue #92).
    private func moveButtons(_ item: PlanItem) -> some View {
        ExerciseMoveButtons(moves: ExerciseOrder.Move.allCases.filter { draft.canMove(item, $0) }) { draft.move(item, $0) }
    }
}

/// At accessibility sizes the summary moves under the name, so the name wraps between words; the
/// edit-mode delete and reorder controls leave too little width beside it.
private struct ItemRow: View {
    let item: PlanItem
    /// "A" in a superset (ADR-012).
    let letter: String?
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    name
                    summary
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
                    name
                    Spacer(minLength: Theme.Space.row)
                    summary
                }
            }
        }
        .contentShape(.rect)
        .accessibilityHint(item.isCardio ? "Intervalle, Dauer und Stufe ändern" : item.isTimed ? "Sätze, Zeit und Gewicht ändern" : "Sätze, Wiederholungen und Gewicht ändern")
    }

    private var name: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
            if item.isCardio {
                Image(systemName: "figure.rower")
                    .foregroundStyle(Color.rad)
                    .accessibilityHidden(true)
            }
            if let letter {
                Label(letter, systemImage: "link")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityLabel(Text("Supersatz \(letter)"))
            }
            Text(item.name)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
        }
    }

    private var summary: some View {
        Text(item.warmups.isEmpty ? item.summary : String(localized: "\(item.summary) · Aufwärmen"))
            .typeRole(.footnote)
            .foregroundStyle(Color.inkSecondary)
            .monospacedDigit()
    }
}

/// Sets of one exercise. Reps and weight, or duration and level, apply to every set.
private struct PlanItemEditor: View {
    @Binding var item: PlanItem
    let app: LoginState
    @State private var replacing = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Button("Übung ersetzen", systemImage: "arrow.triangle.2.circlepath") { replacing = true }
                }
                Stepper(value: $item.setCount, in: PlanItem.setRange) {
                    LabeledContent(item.isCardio ? "Intervalle" : "Sätze", value: "\(item.setCount)")
                }
                if item.isCardio {
                    CardioTargetRows(item: $item)
                } else if item.isTimed {
                    HoldTargetRows(item: $item)
                } else {
                    StrengthTargetRows(item: $item)
                    PlanWarmupSection(item: $item)
                }
            }
            .sheet(isPresented: $replacing) {
                ExercisePicker(app: app) { item.replace(with: $0) }
            }
            .navigationTitle(item.name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) { dismiss() }
                }
            }
        }
    }
}

private struct StrengthTargetRows: View {
    @Binding var item: PlanItem
    @State private var weightText = ""

    var body: some View {
        Stepper(value: $item.reps, in: PlanItem.repsRange) {
            LabeledContent("Wiederholungen", value: "\(item.reps)")
        }
        Stepper(value: $item.restSeconds, in: PlanItem.restRange, step: PlanItem.restStep) {
            LabeledContent("Pause", value: RestPreference.label(item.restSeconds))
                .monospacedDigit()
        }
        LabeledContent("Gewicht") {
            HStack(spacing: Theme.Space.unit) {
                TextField("ohne", text: $weightText)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .foregroundStyle(WeightInput.parse(weightText) == .invalid ? Color.danger : Color.ink)
                    .accessibilityLabel("Gewicht in Kilogramm")
                Text("kg")
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
        }
        .onAppear { weightText = WeightInput.text(for: item.weightKg) }
        .onChange(of: weightText) { _, text in
            switch WeightInput.parse(text) {
            case .empty: item.weightKg = nil
            case .value(let weight): item.weightKg = weight
            case .invalid: break
            }
        }
    }
}

/// Seconds in 5 s steps, rest, and an optional plate of a time exercise (ADR-016).
private struct HoldTargetRows: View {
    @Binding var item: PlanItem
    @State private var weightText = ""

    var body: some View {
        Stepper(value: $item.holdSeconds, in: HoldFormat.range, step: HoldFormat.step) {
            LabeledContent("Zeit", value: HoldFormat.duration(item.holdSeconds))
                .monospacedDigit()
        }
        Stepper(value: $item.restSeconds, in: PlanItem.restRange, step: PlanItem.restStep) {
            LabeledContent("Pause", value: RestPreference.label(item.restSeconds))
                .monospacedDigit()
        }
        LabeledContent("Gewicht") {
            HStack(spacing: Theme.Space.unit) {
                TextField("ohne", text: $weightText)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .foregroundStyle(WeightInput.parse(weightText) == .invalid ? Color.danger : Color.ink)
                    .accessibilityLabel("Gewicht in Kilogramm")
                Text("kg")
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
        }
        .onAppear { weightText = WeightInput.text(for: item.weightKg) }
        .onChange(of: weightText) { _, text in
            switch WeightInput.parse(text) {
            case .empty: item.weightKg = nil
            case .value(let weight): item.weightKg = weight
            case .invalid: break
            }
        }
    }
}

/// Duration in half minutes and level, with the same ranges and wording as the live training.
private struct CardioTargetRows: View {
    @Binding var item: PlanItem

    var body: some View {
        Stepper(value: $item.interval.durationS, in: CardioInterval.durationRange, step: CardioInterval.step) {
            LabeledContent("Dauer", value: CardioFormat.duration(item.interval.durationS))
                .monospacedDigit()
        }
        Stepper(value: $item.level, in: CardioInterval.levelRange) {
            LabeledContent("Stufe", value: item.interval.level.map(String.init) ?? "keine")
                .monospacedDigit()
        }
    }
}

/// "Wann": today, one date, or every week on the chosen days.
private struct PlanTimingSection: View {
    @Binding var draft: PlanDraft

    var body: some View {
        Section {
            Picker("Wann", selection: $draft.timing) {
                ForEach(PlanTiming.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            switch draft.timing {
            case .today:
                EmptyView()
            case .date:
                DatePicker("Datum", selection: $draft.pickedDay, in: Date()..., displayedComponents: .date)
                    .environment(\.timeZone, PlanDraft.berlin)
                    // A date starts on tomorrow, so "Datum" can be saved without touching the picker.
                    .onAppear { if draft.date == nil { draft.date = draft.tomorrow } }
                if let day = draft.date {
                    Text(day.name(.abbreviated))
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
            case .weekly:
                WeekdayChips(selected: $draft.weekdays)
                Toggle("Gewichte mitwachsen lassen", isOn: $draft.progressive)
            }
        } header: {
            Text("Wann")
        } footer: {
            if draft.timing == .weekly {
                Text("Die Pläne für die nächsten 7 Tage entstehen sofort, danach jeden Morgen.")
            }
        }
        .listRowBackground(Color.surface)
    }
}
