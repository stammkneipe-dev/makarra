import SwiftUI

/// The top of the Plan tab: "Mein Trainingsplan" with the running Trainingsplan or the routines,
/// their days, the next unit and "Anpassen". It stays there while the week below changes.
struct PlanHead: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let edits: PlanEditsModel
    /// Pushes the program list, for choosing a plan.
    let openPrograms: () -> Void
    /// Pushes one program's page, where its workouts and rules live.
    let openProgram: (String) -> Void
    /// Opens the planning sheet for a routine.
    let editRoutine: (Template) -> Void
    /// Opens the preview sheet of a permanent or one-week series change.
    let changeSeries: (PlanSeriesRequest) -> Void
    /// True once the screen's 250 ms delay passed while the run or routines still load.
    let showsSkeleton: Bool
    let newRoutine: () -> Void

    @State private var changingDays = false
    @State private var confirmingEnd = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var run: ProgramRun? { programs.run }

    private var activeRun: ProgramRun? {
        guard let run, run.status == .active else { return nil }
        return run
    }

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                titleRow
                if let run = activeRun {
                    runLines(run)
                } else if !planning.loaded || !programs.runLoaded {
                    if showsSkeleton { PlanHeadSkeleton() }
                } else if planning.routines.isEmpty {
                    emptyActions
                }
                if planning.loaded, !planning.routines.isEmpty {
                    routineLines
                }
            }
            .padding(.vertical, Theme.Space.row)
        }
        .listRowBackground(Color.surface)
        .sheet(isPresented: $changingDays) {
            if let run = activeRun {
                ProgramDaysSheet(run: run) { days in
                    Task {
                        await programs.update(.weekdays(days))
                        await programs.load()
                    }
                }
            }
        }
        .confirmationDialog("Plan beenden?", isPresented: $confirmingEnd, titleVisibility: .visible) {
            Button("Beenden", role: .destructive) { Task { await programs.update(.end) } }
        } message: {
            Text("Offene Trainings des Plans werden gelöscht. Erledigte bleiben.")
        }
    }

    private var titleRow: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        return layout {
            Text("Mein Trainingsplan")
                .typeRole(.sectionHead)
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.row) }
            if activeRun != nil || !planning.routines.isEmpty {
                adjustMenu
            }
        }
    }

    /// Program and routine edits in one place. The program changes days through the same sheet as
    /// before; a routine opens its editor.
    private var adjustMenu: some View {
        Menu {
            if let run = activeRun {
                Button("Trainingstage", systemImage: "calendar") {
                    if edits.canChangeSeries {
                        changeSeries(PlanSeriesRequest(
                            source: .program(programRunID: run.id),
                            title: run.title,
                            change: .weekdays(run.weekdays),
                            currentWeekdays: run.weekdays,
                            sessionsPerWeek: run.sessionsPerWeek))
                    } else {
                        changingDays = true
                    }
                }
                Button("Plan ansehen", systemImage: "calendar.badge.checkmark") {
                    if let id = run.programID { openProgram(id) }
                }
                Button("Plan beenden", systemImage: "stop", role: .destructive) { confirmingEnd = true }
            }
            ForEach(planning.routines) { routine in
                Menu(routine.title) {
                    Button("Trainingstage", systemImage: "calendar") {
                        if edits.canChangeSeries {
                            changeSeries(PlanSeriesRequest(
                                source: .routine(templateID: routine.id),
                                title: routine.title,
                                change: .weekdays(routine.weekdays),
                                currentWeekdays: routine.weekdays,
                                sessionsPerWeek: nil))
                        } else {
                            editRoutine(routine)
                        }
                    }
                    Button("Übungen ändern", systemImage: "dumbbell") { editRoutine(routine) }
                }
            }
        } label: {
            Label("Anpassen", systemImage: "slider.horizontal.3")
                .typeRole(.subhead)
        }
    }

    private func runLines(_ run: ProgramRun) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(summary(run))
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            ProgressView(value: Double(run.sessionsDone), total: Double(max(run.sessionsTotal, 1)))
                .tint(Color.kraft)
            if let next = run.next {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text("Nächste Einheit: \(next.workoutTitle)")
                        .typeRole(.body)
                        .fixedSize(horizontal: false, vertical: true)
                    if let day = next.plannedOn {
                        Text(day.name(.abbreviated))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// "Ganzkörper A/B · Woche 3 von 8 · Mo, Mi, Fr".
    private func summary(_ run: ProgramRun) -> String {
        var parts = [run.title]
        parts.append("Woche \(run.currentWeek) von \(run.weeks)")
        if !run.weekdays.isEmpty {
            parts.append(run.weekdays.map(\.short).joined(separator: ", "))
        }
        return parts.joined(separator: " · ")
    }

    private var routineLines: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            if activeRun == nil {
                ForEach(planning.routines) { routine in
                    Button { editRoutine(routine) } label: {
                        HStack(alignment: .firstTextBaseline) {
                            Text(routine.title)
                                .typeRole(.body)
                                .foregroundStyle(routine.paused ? Color.inkTertiary : Color.ink)
                            Spacer(minLength: Theme.Space.row)
                            Text(RoutineFormat.line(routine))
                                .typeRole(.caption)
                                .foregroundStyle(Color.inkTertiary)
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                }
            } else {
                Text("Routinen: " + planning.routines.map(\.title).joined(separator: ", "))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
        }
    }

    private var emptyActions: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text("Noch kein Trainingsplan und keine Routine.")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Button(action: openPrograms) {
                    Label("Trainingsplan wählen", systemImage: "calendar.badge.checkmark")
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(.rect)
                }
                Button(action: newRoutine) {
                    Label("Routine anlegen", systemImage: "plus")
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(.rect)
                }
            }
            // Automatic list buttons would both fire for a single tap anywhere in the row.
            .buttonStyle(.borderless)
            .labelStyle(.titleAndIcon)
            .font(.footnote)
            .fixedSize(horizontal: false, vertical: true)
        }
    }
}
