import SwiftUI

struct LiveTrainingView: View {
    @Bindable var training: TrainingModel
    @State private var picking = false
    @State private var ordering = false
    @State private var confirmingDiscard = false
    @State private var confirmingFinish = false
    @State private var howTo: ExerciseRef?
    @FocusState private var focusedWeight: UUID?
    /// The reps or weight chip the docked adjuster edits; nil while no value is being changed.
    @State private var adjusting: SetValueSelection?
    /// The value that flies between its chip and the adjuster.
    @Namespace private var valueMorph
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if let draft = training.draft {
            ScrollViewReader { rows in
                List {
                    if training.draftSaveFailed {
                        DraftSaveWarning { training.retryDraftSave() }
                    }
                    if draft.exercises.isEmpty {
                        EmptyWorkout { picking = true }
                            .listRowBackground(Color.surface)
                    }
                    ForEach(draft.exercises) { exercise in
                        let letter = draft.letter(of: exercise)
                        Section {
                            ForEach(Array(exercise.sets.enumerated()), id: \.element.id) { index, set in
                                if let seconds = set.hold {
                                    TimeSetRow(training: training, exerciseID: exercise.id, set: set, seconds: seconds, label: exercise.label(of: set, letter: letter), focused: $focusedWeight)
                                } else if let interval = set.cardio {
                                    CardioSetRow(training: training, exerciseID: exercise.id, set: set, interval: interval, number: index + 1)
                                } else {
                                    SetRow(training: training, exerciseID: exercise.id, set: set, label: exercise.label(of: set, letter: letter), focused: $focusedWeight, selection: $adjusting, valueMorph: valueMorph)
                                }
                            }
                        } header: {
                            ExerciseHeader(training: training, draft: draft, exercise: exercise, letter: letter) { howTo = $0 }
                        } footer: {
                            if let notes = exercise.notes {
                                Text(notes)
                            }
                        }
                    }
                    if !draft.exercises.isEmpty {
                        FinishRow(training: training, draft: draft) { confirmingFinish = true }
                    }
                }
                // A tap in the list beside the chips puts the adjuster away; the chips' and checks'
                // own buttons still win.
                .modifier(TapToClose(active: adjusting != nil) { $adjusting.select(nil, reduceMotion: reduceMotion) })
                // The adjuster is taller than the bars it replaces: the bottom inset grows with it, and
                // the set being edited scrolls up out from under it, in the same spring.
                .onChange(of: adjusting) { old, new in
                    guard old == nil, let new else { return }
                    withAnimation(Theme.Motion.adjuster(reduceMotion: reduceMotion)) { rows.scrollTo(new.setID) }
                }
                .scrollEdgeEffectStyle(.soft, for: .bottom)
                .scrollContentBackground(.hidden)
                .scrollDismissesKeyboard(.interactively)
                .navigationTitle(draft.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .keyboard) {
                        Spacer()
                        Button("Fertig") { focusedWeight = nil }
                            .bold()
                    }
                    ToolbarItem(placement: .topBarLeading) {
                        Button("Verwerfen", role: .destructive) { confirmingDiscard = true }
                    }
                    if draft.exercises.count > 1 {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("Reihenfolge", systemImage: "arrow.up.arrow.down") { ordering = true }
                        }
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { picking = true } label: {
                            Label("Übung hinzufügen", systemImage: "plus")
                        }
                    }
                }
                .safeAreaBar(edge: .bottom) {
                    BottomBar(training: training, draft: draft, adjusting: $adjusting, focused: $focusedWeight, valueMorph: valueMorph) { confirmingFinish = true }
                }
                // Ticking the set off, in its row or in the adjuster, puts the adjuster away.
                .onChange(of: draft) { previous, next in
                    if let open = adjusting, next.shouldCloseAdjuster(open, after: previous) { $adjusting.select(nil, reduceMotion: reduceMotion) }
                }
                .sheet(isPresented: $picking) {
                    ExercisePicker(app: training.app) { training.addExercise($0) }
                }
                .sheet(isPresented: $ordering) {
                    ExerciseOrderList(rows: orderRows(draft), disabled: false) { source, destination in
                        training.moveExercises(from: source, to: destination)
                    } move: { row, move in
                        if let exercise = draft.exercises.first(where: { $0.id.uuidString == row.id }) {
                            training.move(exerciseID: exercise.id, move)
                        }
                    }
                }
                .sheet(item: $howTo) { ref in
                    ExerciseDetailSheet(app: training.app, ref: ref)
                }
            }
            .confirmationDialog("Training verwerfen?", isPresented: $confirmingDiscard, titleVisibility: .visible) {
                Button("Verwerfen", role: .destructive) { Task { await training.discard() } }
            } message: {
                Text("Die erledigten Sätze werden nicht gespeichert.")
            }
            // An alert, not a sheet at the bottom: "Beenden" must not land where the thumb just tapped.
            .alert("Training beenden?", isPresented: $confirmingFinish) {
                Button("Weiter trainieren", role: .cancel) {}
                Button("Beenden") { Task { await training.finish() } }
            } message: {
                let open = draft.openSetCount
                if open > 0 {
                    Text("Noch \(open) Sätze offen. Offene Sätze werden nicht gespeichert.")
                } else {
                    Text("Alle Sätze erledigt.")
                }
            }
            .alert("Nicht gespeichert", item: $training.finishError) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text("\(error.userMessage) Das Training bleibt erhalten, versuch es gleich noch einmal.")
            }
        }
    }
}

/// The name of an exercise with its how-to and "…" buttons. At accessibility sizes the name gets
/// the full width and the buttons go below it; beside them it broke per syllable (#238).
private struct ExerciseHeader: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let exercise: WorkoutDraft.DraftExercise
    let letter: String?
    let open: (ExerciseRef) -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 0) {
                title
                HStack(spacing: Theme.Space.row) { buttons }
            }
        } else {
            HStack {
                title
                Spacer()
                buttons
            }
        }
    }

    private var title: some View {
        VStack(alignment: .leading, spacing: 0) {
            SupersetTitle(name: exercise.name, letter: letter, partners: draft.partners(of: exercise).map(\.name))
            MachineSettingsLine(app: training.app, exerciseID: exercise.exerciseID, name: exercise.name)
        }
    }

    @ViewBuilder private var buttons: some View {
        ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.name, open: open)
        ExerciseMenu(training: training, draft: draft, exercise: exercise)
    }
}

/// Non-blocking: the workout on screen is fine, only the crash copy on disk is stale (#134).
private struct DraftSaveWarning: View {
    let retry: () -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.cardGap) {
            Label("Training nicht auf dem Gerät gesichert. Bei einem Absturz gehen Änderungen verloren.", systemImage: "exclamationmark.triangle.fill")
                .typeRole(.footnote)
                .foregroundStyle(Color.danger)
            Spacer(minLength: 0)
            Button("Erneut versuchen", action: retry)
                .typeRole(.footnote)
        }
        .listRowBackground(Color.surface)
    }
}

extension LiveTrainingView {
    /// The rows of "Reihenfolge", read from the current draft on every change.
    private func orderRows(_ draft: WorkoutDraft) -> [ExerciseOrderList.Row] {
        draft.exercises.map { exercise in
            ExerciseOrderList.Row(
                id: exercise.id.uuidString, name: exercise.name, letter: draft.letter(of: exercise),
                moves: ExerciseOrder.Move.allCases.filter { draft.canMove(exercise, $0) }
            )
        }
    }
}

/// A workout without exercises, as after "Ohne Plan starten": the add action in the list itself,
/// so the first exercise does not depend on finding the toolbar's plus.
private struct EmptyWorkout: View {
    let add: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label("Noch keine Übung", systemImage: AppTab.kraft.symbol)
        } description: {
            Text("Wähle die erste Übung, dann trägst du hier deine Sätze ein.")
        } actions: {
            Button("Übung hinzufügen", systemImage: "plus", action: add)
                // Same as TrackerEmptyState: a list row would give the Label an icon column.
                .labelStyle(.titleAndIcon)
                .buttonSizing(.fitted)
                .buttonStyle(.glassProminent)
                .tint(Color.kraftFill)
        }
    }
}

/// Closes the set adjuster on a tap that no button in the list took.
private struct TapToClose: ViewModifier {
    let active: Bool
    let close: () -> Void

    func body(content: Content) -> some View {
        if active {
            content.onTapGesture(perform: close)
        } else {
            content
        }
    }
}

/// "Training beenden" after the last exercise, in the list rather than floating, so it is reached
/// on purpose (issue #227). It asks first, like the floating button does.
private struct FinishRow: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let confirm: () -> Void

    var body: some View {
        Section {
            Button(action: confirm) {
                Text("Training beenden · \(draft.doneWorkSetCount) Sätze")
                    .frame(maxWidth: .infinity)
            }
            .disabled(!draft.canFinish || training.finishing)
            .listRowBackground(Color.surface)
        }
    }
}

/// The floating controls above the sets: the countdown with its skip button, then one button
/// that does what `WorkoutDraft.floatingAction` says. Glass, because it is the control layer;
/// the set rows below stay paper. At accessibility sizes both share one row (#238), timer and
/// button about 1:2 and the same height: stacked they covered about half the screen. A tapped
/// reps or weight chip replaces both with the `SetAdjuster`: in one glass container and with
/// shared glass ids, "Satz erledigt" melts into the adjuster and back.
private struct BottomBar: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    @Binding var adjusting: SetValueSelection?
    let focused: FocusState<UUID?>.Binding
    let valueMorph: Namespace.ID
    let confirmFinish: () -> Void
    @Namespace private var glass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GlassEffectContainer(spacing: Theme.Space.cardGap) {
            Group {
                if let current = adjusting {
                    SetAdjuster(training: training, draft: draft, current: current, selection: $adjusting, focused: focused, valueMorph: valueMorph)
                        .glassEffectID(GlassID.action, in: glass)
                } else {
                    timerAndAction
                }
            }
            .glassEffectTransition(reduceMotion ? .materialize : .matchedGeometry)
            .padding(.horizontal, Theme.Space.edge)
            .padding(.bottom, Theme.Space.row)
        }
        // Beyond this the bar would cover most of the sets it floats over.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }

    @ViewBuilder private var timerAndAction: some View {
        if dynamicTypeSize.isAccessibilitySize {
            OneThirdSplit(spacing: Theme.Space.cardGap) {
                timer(compact: true)
                actionButton(compact: true)
            }
        } else {
            VStack(spacing: Theme.Space.cardGap) {
                timer(compact: false)
                actionButton(compact: false)
            }
        }
    }

    /// The glass the adjuster morphs out of and back into.
    private enum GlassID: Hashable {
        case timer
        case action
    }

    @ViewBuilder
    private func timer(compact: Bool) -> some View {
        if let running = draft.stopwatch {
            StopwatchBar(running: running, name: draft.exercises.first { $0.id == running.exerciseID }?.name ?? draft.title, compact: compact)
                .glassEffectID(GlassID.timer, in: glass)
        } else if let endsAt = draft.rest.endsAt, endsAt > Date() {
            RestBar(endsAt: endsAt, total: draft.rest.total, interval: draft.rest.isInterval, compact: compact) {
                Task { await training.skipRest() }
            }
            .glassEffectID(GlassID.timer, in: glass)
        }
    }

    private func actionButton(compact: Bool) -> some View {
        let action = draft.floatingAction
        return Button {
            if action == .finish {
                confirmFinish()
            } else {
                Task { await training.perform(action) }
            }
        } label: {
            Group {
                if training.finishing {
                    ProgressView()
                } else {
                    FloatingLabel(action: action, doneWorkSets: draft.doneWorkSetCount, compact: compact)
                        .multilineTextAlignment(.center)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: compact ? .infinity : nil)
        }
        .buttonStyle(.glassProminent)
        // Two lines in a capsule turn it into a circle.
        .buttonBorderShape(compact ? .roundedRectangle(radius: Theme.Radius.control) : .capsule)
        .controlSize(.large)
        .tint(Color.kraftFill)
        .disabled(action == .none || training.finishing)
        .glassEffectID(GlassID.action, in: glass)
        .accessibilityLabel(accessibilityLabel(action))
    }

    private func accessibilityLabel(_ action: FloatingAction) -> String {
        switch action {
        case .completeNext(_, let label): String(localized: "\(label) erledigen")
        case .startStopwatch(_, let label): String(localized: "\(label) starten")
        case .stopStopwatch: String(localized: "Stoppuhr stoppen")
        case .finish, .none: String(localized: "Training beenden · \(draft.doneWorkSetCount) Sätze")
        }
    }
}

/// The button's title, with the set it acts on underneath. `compact` in the one-row bar: the
/// title alone, wrapping; the exercise is right above it, and VoiceOver still reads the set from
/// the button's label.
private struct FloatingLabel: View {
    let action: FloatingAction
    let doneWorkSets: Int
    let compact: Bool

    var body: some View {
        switch action {
        case .completeNext(_, let label):
            titled("Satz erledigt", label)
        case .startStopwatch(_, let label):
            titled("Start", label)
        case .stopStopwatch:
            Text("Stopp").lineLimit(lines)
        case .finish, .none:
            Text("Training beenden · \(doneWorkSets) Sätze").lineLimit(lines)
        }
    }

    private var lines: Int? { compact ? nil : 1 }

    @ViewBuilder
    private func titled(_ title: LocalizedStringKey, _ label: String) -> some View {
        if compact {
            Text(title)
        } else {
            VStack(spacing: 0) {
                Text(title).lineLimit(1)
                Text(label)
                    .typeRole(.footnote)
                    .lineLimit(1)
                    .opacity(0.85)
            }
        }
    }
}

/// Two views in one row, the first a third of the width and the second the rest, both as tall
/// as the taller one and centred on each other. A single view gets the whole row.
private struct OneThirdSplit: Layout {
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let widths = widths(proposal.width ?? 0, count: subviews.count)
        let height = zip(subviews, widths).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }.max() ?? 0
        return CGSize(width: proposal.width ?? widths.reduce(0, +), height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (subview, width) in zip(subviews, widths(bounds.width, count: subviews.count)) {
            subview.place(at: CGPoint(x: x, y: bounds.midY), anchor: .leading, proposal: ProposedViewSize(width: width, height: bounds.height))
            x += width + spacing
        }
    }

    private func widths(_ total: CGFloat, count: Int) -> [CGFloat] {
        guard count > 1 else { return [total] }
        let first = (total - spacing) / 3
        return [first, total - spacing - first]
    }
}

/// The running stopwatch above the floating button, which shows "Stopp": the time counting up
/// and the target. `compact` in the one-row bar: the time alone, the button names the exercise.
private struct StopwatchBar: View {
    let running: WorkoutDraft.Stopwatch
    let name: String
    let compact: Bool

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: 0) {
                if compact {
                    ViewThatFits(in: .horizontal) {
                        time(.metric)
                        time(.sectionHead)
                    }
                } else {
                    time(.display)
                }
                if !compact {
                    Text(running.targetS.map { String(localized: "\(name) · Ziel \(HoldFormat.duration($0))") } ?? name)
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, compact ? Theme.Space.row : Theme.Space.cardPad)
            .padding(.vertical, Theme.Space.row)
            .frame(maxWidth: .infinity, maxHeight: compact ? .infinity : nil, alignment: compact ? .center : .leading)
            .glassEffect(.regular, in: compact ? AnyShape(.rect(cornerRadius: Theme.Radius.control)) : AnyShape(.capsule))
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Stoppuhr")
    }

    private func time(_ role: TypeRole) -> some View {
        Text(running.startedAt, style: .timer)
            .typeRole(role)
            .monospacedDigit()
            .lineLimit(1)
            .fixedSize()
            .foregroundStyle(Color.ink)
    }
}

/// The rest or interval countdown with its skip button. `compact` in the one-row bar: the time
/// and an icon-only skip button share one tile without the progress bar, side by side when they
/// fit the third, else the button under the time.
private struct RestBar: View {
    let endsAt: Date
    let total: TimeInterval
    /// A cardio interval counts down here like a rest, in the Ausdauer color.
    let interval: Bool
    let compact: Bool
    let skip: () -> Void

    var body: some View {
        Group {
            if compact {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 0) {
                        time(.metric)
                        skipIcon
                    }
                    VStack(spacing: 0) {
                        time(.metric)
                        skipIcon
                    }
                    VStack(spacing: 0) {
                        time(.sectionHead)
                        skipIcon
                    }
                }
                .padding(.horizontal, Theme.Space.row)
                .padding(.vertical, Theme.Space.unit)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .glassEffect(.regular, in: .rect(cornerRadius: Theme.Radius.control))
            } else {
                HStack(spacing: Theme.Space.cardGap) {
                    countdown
                    Button(action: skip) {
                        Text(skipTitle)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                    }
                    .buttonStyle(.glass)
                    .controlSize(.large)
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(interval ? "Ausdauer" : "Pause")
    }

    private var skipTitle: LocalizedStringKey { interval ? "Beenden" : "Überspringen" }

    private var skipIcon: some View {
        Button(action: skip) {
            Label(skipTitle, systemImage: "forward.end.fill")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(Color.kraftInk)
    }

    private var start: Date { endsAt.addingTimeInterval(-total) }

    private func time(_ role: TypeRole) -> some View {
        Text(timerInterval: start...endsAt, countsDown: true)
            .typeRole(role)
            .monospacedDigit()
            .lineLimit(1)
            // The progress bar is greedy; without this the countdown shrinks to "1:…".
            .fixedSize()
            .foregroundStyle(Color.ink)
    }

    private var countdown: some View {
        HStack(spacing: Theme.Space.cardGap) {
            time(.display)
            ProgressView(timerInterval: start...endsAt, countsDown: true) {
                EmptyView()
            } currentValueLabel: {
                EmptyView()
            }
            .tint(interval ? Color.rad : Color.kraft)
            // The countdown beside it says the same; as an element the 4 pt bar failed the hit-region audit (#238).
            .accessibilityHidden(true)
        }
        .padding(.horizontal, Theme.Space.cardPad)
        .padding(.vertical, Theme.Space.row)
        .glassEffect(.regular, in: .capsule)
    }
}
