import SwiftUI

/// A finished run: sessions, weight moved, start to end per main lift, and how to go on. No
/// confetti; one `.success` haptic when it first shows.
struct ProgramCompletionView: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let run: ProgramRun
    /// Opens a plan's detail on the Kraft tab's path.
    let openProgram: (String) -> Void
    @State private var repeating: ProgramStartDraft?
    @State private var shown = false

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Label {
                Text("Trainingsplan abgeschlossen")
            } icon: {
                Image(systemName: "calendar.badge.checkmark")
                    .foregroundStyle(Color.kraft)
            }
            .typeRole(.sectionHead)
            Text(run.title)
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            if let summary = run.summary {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text(ProgramFormat.sessionsDone(summary.sessionsDone))
                    if summary.volumeKg > 0 {
                        Text(ProgramFormat.moved(summary.volumeKg))
                    }
                }
                .typeRole(.body)
                .monospacedDigit()
                ForEach(summary.lifts) { lift in
                    if let line = ProgramFormat.lift(lift) {
                        LiftLine(name: lift.displayName, line: line)
                    }
                }
                if perDumbbell {
                    Text("Gewichte pro Kurzhantel.")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
            }
            actions
                .padding(.top, Theme.Space.unit)
        }
        .padding(.vertical, Theme.Space.row)
        .sensoryFeedback(.success, trigger: shown) { _, now in now }
        .onAppear { shown = true }
        .sheet(item: $repeating) { draft in
            ProgramStartSheet(programs: programs, planning: planning, draft: draft)
        }
    }

    private var perDumbbell: Bool {
        programs.program(id: run.programID)?.equipment == .dumbbells
    }

    @ViewBuilder
    private var actions: some View {
        Button {
            repeating = ProgramStartDraft(repeating: run, perDumbbell: perDumbbell, weeklyTarget: programs.weeklyTarget)
        } label: {
            Label("Wiederholen", systemImage: "arrow.clockwise")
                .foregroundStyle(.white)
        }
        .labelStyle(.titleAndIcon)
        .buttonSizing(.flexible)
        .buttonStyle(.glassProminent)
        .tint(Color.kraftFill)
        if let next = programs.program(id: run.programID)?.nextProgramID {
            Button { openProgram(next) } label: {
                Label("Nächster Plan", systemImage: "arrow.right")
            }
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .buttonStyle(.glass)
        }
        Button { Task { await programs.update(.dismiss) } } label: {
            Label("Schließen", systemImage: "xmark")
        }
        .labelStyle(.titleAndIcon)
        .buttonSizing(.flexible)
        .buttonStyle(.glass)
    }
}

private struct LiftLine: View {
    let name: String
    let line: String
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        layout {
            Text(name)
                .typeRole(.body)
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.row) }
            Text(line)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }
}

extension ProgramStartDraft: Identifiable {
    var id: String { requestID }
}
