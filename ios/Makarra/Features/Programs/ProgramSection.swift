import SwiftUI

/// A Trainingsplan to push, by id, so a link and a button open the same detail.
struct ProgramRoute: Hashable {
    let id: String
}

/// The two ways from the Kraft tab into the programs pages. Pushed as values so every page in
/// the tab lives on one path; a closure link plus a value link shows the value page underneath.
enum ProgramsEntry: Hashable {
    case list
    case onboarding
}

/// The Trainingsplan section in the Kraft tab: a way in without a run, the progress card with
/// "Training starten" while one runs, and the summary once it is done.
struct ProgramSection: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let start: (Plan) -> Void
    @Binding var path: NavigationPath

    var body: some View {
        if programs.runLoaded {
            Section {
                if let run = programs.run {
                    switch run.status {
                    case .active:
                        ProgramRunCard(programs: programs, run: run, start: start)
                    case .completed, .ended, .unknown:
                        ProgramCompletionView(programs: programs, planning: planning, run: run) { path.append(ProgramRoute(id: $0)) }
                    }
                } else if !programs.hasHistory {
                    ProgramWelcomeCard(path: $path)
                } else {
                    NavigationLink(value: ProgramsEntry.list) {
                        Label("Trainingsplan wählen", systemImage: "calendar.badge.checkmark")
                    }
                }
            } header: {
                Text("Trainingsplan")
            }
            .listRowBackground(Color.surface)
        }
    }
}

/// Title, week and session, the next workout, and the start button. Days and weights change in
/// the menu.
private struct ProgramRunCard: View {
    let programs: ProgramModel
    let run: ProgramRun
    let start: (Plan) -> Void
    @State private var editingDays = false
    @State private var confirmingEnd = false
    @State private var starting = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            header
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(progressLine)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .monospacedDigit()
                ProgressView(value: Double(run.sessionsDone), total: Double(max(run.sessionsTotal, 1)))
                    .tint(Color.kraft)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(String(localized: "Trainingsplan \(run.title)"))
            .accessibilityValue(progressLine)
            if let next = run.next {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text("Als Nächstes: \(next.workoutTitle)")
                        .typeRole(.body)
                    if let day = next.plannedOn {
                        Text(day.name())
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                    if next.deload {
                        Label(ProgramFormat.deload(percent: deloadPercent), systemImage: "arrow.down.right")
                            .typeRole(.footnote)
                            .foregroundStyle(Color.inkSecondary)
                    }
                }
                Button(action: startNext) {
                    Label("Training starten", systemImage: "play.fill")
                        .foregroundStyle(.white)
                }
                .labelStyle(.titleAndIcon)
                .buttonSizing(.flexible)
                .buttonStyle(.glassProminent)
                .tint(Color.kraftFill)
                .disabled(starting)
                .padding(.top, Theme.Space.unit)
            }
        }
        .padding(.vertical, Theme.Space.row)
        .sheet(isPresented: $editingDays) {
            ProgramDaysSheet(run: run) { days in Task { await programs.update(.weekdays(days)) } }
        }
        .confirmationDialog("Plan beenden?", isPresented: $confirmingEnd, titleVisibility: .visible) {
            Button("Beenden", role: .destructive) { Task { await programs.update(.end) } }
        } message: {
            Text("Offene Trainings des Plans werden gelöscht. Erledigte bleiben.")
        }
    }

    @ViewBuilder
    private var header: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        layout {
            Text(run.title)
                .typeRole(.sectionHead)
            if !dynamicTypeSize.isAccessibilitySize { Spacer() }
            Menu {
                Button("Tage ändern", systemImage: "calendar") { editingDays = true }
                Toggle("Gewichte mitwachsen lassen", systemImage: "arrow.up.right", isOn: Binding(
                    get: { run.progressive },
                    set: { on in Task { await programs.update(.progressive(on)) } }))
                Button("Plan beenden", systemImage: "stop", role: .destructive) { confirmingEnd = true }
            } label: {
                Label("Plan bearbeiten", systemImage: "ellipsis.circle")
                    .labelStyle(.iconOnly)
            }
        }
    }

    private var progressLine: String {
        let number = min(run.next?.number ?? run.sessionsDone, run.sessionsTotal)
        return ProgramFormat.week(run.currentWeek, of: run.weeks) + " · " + ProgramFormat.session(number, of: run.sessionsTotal)
    }

    /// The run stores no deload share, so it comes from the program; 70 % is the API default.
    private var deloadPercent: Int { programs.program(id: run.programID)?.deloadLoadPercent ?? 70 }

    private func startNext() {
        starting = true
        Task {
            if let plan = await programs.planToday() { start(plan) }
            starting = false
        }
    }
}

/// "Tage ändern": none or exactly the plan's sessions per week.
private struct ProgramDaysSheet: View {
    let run: ProgramRun
    let save: ([Weekday]) -> Void
    @State private var fixed: Bool
    @State private var days: Set<Weekday>
    @Environment(\.dismiss) private var dismiss

    init(run: ProgramRun, save: @escaping ([Weekday]) -> Void) {
        self.run = run
        self.save = save
        _fixed = State(initialValue: !run.weekdays.isEmpty)
        _days = State(initialValue: Set(run.weekdays))
    }

    private var valid: Bool { !fixed || days.count == run.sessionsPerWeek }

    var body: some View {
        NavigationStack {
            Form {
                ProgramDaysRows(fixed: $fixed, days: $days, sessionsPerWeek: run.sessionsPerWeek)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Tage ändern")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm) {
                        save(fixed ? days.sorted() : [])
                        dismiss()
                    }
                    .disabled(!valid)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// "An festen Tagen trainieren" with the chips and the rule that explains a disabled save.
struct ProgramDaysRows: View {
    @Binding var fixed: Bool
    @Binding var days: Set<Weekday>
    let sessionsPerWeek: Int

    var body: some View {
        Section {
            Toggle("An festen Tagen trainieren", isOn: $fixed)
            if fixed {
                WeekdayChips(selected: $days)
            }
        } header: {
            Text("Tage")
        } footer: {
            if fixed {
                Text(days.count == sessionsPerWeek
                    ? String(localized: "Die Pläne für die nächsten 7 Tage entstehen sofort, danach jeden Morgen.")
                    : String(localized: "Wähle \(sessionsPerWeek) Tage."))
            } else {
                Text("Ohne feste Tage startest du die nächste Einheit, wann du willst.")
            }
        }
        .listRowBackground(Color.surface)
    }
}

extension Plan {
    /// "Einheit 4 von 24" with the loaded run, "Trainingsplan" without it.
    func programLine(run: ProgramRun?) -> String? {
        guard let session = programSession else { return nil }
        if let run, run.id == programRunID { return ProgramFormat.session(session, of: run.sessionsTotal) }
        return String(localized: "Trainingsplan")
    }
}
