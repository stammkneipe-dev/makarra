import SwiftUI

/// "Verschieben" on one unit: pick another day of the shown week, see what already sits there,
/// and move only this unit. The series and its origin day stay.
struct PlanMoveSheet: View {
    let plan: Plan
    let today: CalendarDate
    let week: PlanWeek
    /// The open plans of the shown week, for the same-series check and the day list.
    let plans: [Plan]
    let edits: PlanEditsModel
    /// Runs after a successful move: reload week and Heute.
    let onMoved: () -> Void
    /// Runs on "Neu laden" after a conflict.
    let onReload: () -> Void

    @State private var target: CalendarDate
    @State private var moving = false
    @Environment(\.dismiss) private var dismiss

    init(plan: Plan, today: CalendarDate, week: PlanWeek, plans: [Plan], edits: PlanEditsModel, onMoved: @escaping () -> Void, onReload: @escaping () -> Void) {
        self.plan = plan
        self.today = today
        self.week = week
        self.plans = plans
        self.edits = edits
        self.onMoved = onMoved
        self.onReload = onReload
        _target = State(initialValue: plan.plannedOn)
    }

    private var move: PlanMove { PlanMove(plan: plan, today: today, week: week, plans: plans) }

    private var problem: PlanMoveProblem? { move.problem(for: target) }

    private var changed: Bool { target != plan.plannedOn }

    private var otherPlans: [Plan] {
        plans.filter { $0.id != plan.id && $0.plannedOn == target && $0.status == .planned }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text(plan.title)
                        .typeRole(.sectionHead)
                    if changed {
                        Text("\(plan.plannedOn.name()) → \(target.name())")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    } else {
                        Text(plan.plannedOn.name())
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                        Text("Wähle einen anderen Tag.")
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
                .listRowBackground(Color.surface)

                Section {
                    dayPicker
                } header: {
                    Text("Neuer Tag")
                } footer: {
                    if let text = problemText {
                        Text(text)
                            .foregroundStyle(problem == nil ? Color.inkTertiary : Color.danger)
                    } else {
                        Text("Nur diese Einheit. Die Serie und ihr Ursprungstag bleiben.")
                    }
                }
                .listRowBackground(Color.surface)

                if !otherPlans.isEmpty {
                    Section("An diesem Tag") {
                        ForEach(otherPlans) { other in
                            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                                Text(other.title)
                                    .typeRole(.body)
                                Text(other.programLine(run: nil) ?? other.displayNotes ?? "")
                                    .typeRole(.caption)
                                    .foregroundStyle(Color.inkTertiary)
                            }
                        }
                    }
                    .listRowBackground(Color.surface)
                }

                if let conflict = edits.conflict {
                    Section {
                        Text(conflict.message)
                            .typeRole(.subhead)
                            .foregroundStyle(Color.danger)
                        if conflict.needsReload {
                            Button("Neu laden", systemImage: "arrow.clockwise") {
                                dismiss()
                                onReload()
                            }
                        }
                    }
                    .listRowBackground(Color.surface)
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Verschieben")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(confirmTitle, systemImage: "checkmark") { submit() }
                        .disabled(!changed || problem != nil || moving)
                }
            }
            .logErrorAlert(edits.conflict == nil ? edits.error : nil) { edits.clearError() }
        }
        .presentationDetents([.medium, .large])
    }

    private var confirmTitle: String {
        changed
            ? String(localized: "Nur diese Einheit auf \(target.name(.abbreviated)) verschieben")
            : String(localized: "Tag wählen")
    }

    private var dayPicker: some View {
        ScrollView(.horizontal) {
            HStack(spacing: Theme.Space.unit) {
                ForEach(move.days, id: \.self) { day in
                    let chosen = day == target
                    let blocked = move.problem(for: day) != nil
                    Button { target = day } label: {
                        VStack(spacing: 2) {
                            Text(week.weekday(of: day)?.short ?? "")
                                .typeRole(.caption)
                            Text(day.day.formatted())
                                .typeRole(.body)
                                .monospacedDigit()
                            Text(count(on: day))
                                .typeRole(.caption)
                                .foregroundStyle(Color.inkTertiary)
                        }
                        .foregroundStyle(chosen ? Color.kraftInk : (blocked ? Color.inkTertiary : Color.ink))
                        .frame(minWidth: 44, minHeight: 64)
                        .background(chosen ? Color.kraftSoft : Color.clear, in: .rect(cornerRadius: Theme.Radius.control))
                        .overlay {
                            if chosen {
                                RoundedRectangle(cornerRadius: Theme.Radius.control)
                                    .strokeBorder(Color.kraftInk)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(day.name())
                    .accessibilityIdentifier("move-day-\(week.weekday(of: day)?.rawValue ?? 0)")
                }
            }
            .padding(.vertical, Theme.Space.unit)
        }
        .scrollIndicators(.hidden)
    }

    private func count(on day: CalendarDate) -> String {
        let units = plans.filter { $0.plannedOn == day && $0.status == .planned }.count
        return units == 0 ? String(localized: "frei") : "\(units)"
    }

    private var problemText: String? {
        switch problem {
        case .beforeToday: String(localized: "Nur ab heute.")
        case .outsideWeek: String(localized: "Nur innerhalb dieser Woche.")
        case .sameSeriesOnDay(let title): String(localized: "\(title) dieser Serie liegt schon dort.")
        case .overtakesNext(let title): String(localized: "Das würde \(title) überholen.")
        case nil: nil
        }
    }

    private func submit() {
        moving = true
        Task {
            defer { moving = false }
            edits.clearError()
            guard await edits.move(plan, to: target) != nil else { return }
            onMoved()
            dismiss()
        }
    }
}
