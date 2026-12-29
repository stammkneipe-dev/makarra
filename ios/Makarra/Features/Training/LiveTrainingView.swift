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
    /// The set whose typed weight is currently invalid; blocks completion until corrected (#41).
    @State private var invalidWeightSet: UUID?
    /// The value that flies between its chip and the adjuster.
    @Namespace private var valueMorph
    /// The same device setting as Einstellungen → Training (#373), so the decision can be made
    /// right where it matters; it never leaves this phone.
    @AppStorage(KeepScreenOnPreference.key) private var keepScreenOn = KeepScreenOnPreference.defaultOn
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if let draft = training.draft {
            // The one set the bar acts on, read once so every row agrees (#310).
            let highlight = draft.setHighlight
            ScrollViewReader { rows in
                List {
                    if training.draftSaveFailed {
                        DraftSaveWarning { training.retryDraftSave() }
                    }
                    if training.watchReconnectState != .none {
                        WatchReconnectWarning(state: training.watchReconnectState) {
                            training.reconnectWatch()
                        }
                    }
                    if let problem = draft.validationProblem {
                        DraftValidationWarning(problem: problem)
                    }
                    if draft.exercises.isEmpty {
                        EmptyWorkout { picking = true }
                            .listRowBackground(Color.surface)
                    }
                    if !dynamicTypeSize.isAccessibilitySize, !draft.exercises.isEmpty {
                        WorkoutProgressRow(draft: draft)
                    }
                    ForEach(draft.exercises) { exercise in
                        let letter = draft.letter(of: exercise)
                        Section {
                            ForEach(Array(exercise.sets.enumerated()), id: \.element.id) { index, set in
                                if let seconds = set.hold {
                                    TimeSetRow(training: training, exerciseID: exercise.id, set: set, seconds: seconds, label: exercise.label(of: set, letter: letter), status: highlight?.status(exerciseID: exercise.id, setID: set.id), focused: $focusedWeight, invalidWeightSet: $invalidWeightSet)
                                } else if let interval = set.cardio {
                                    CardioSetRow(training: training, exerciseID: exercise.id, set: set, interval: interval, number: index + 1, status: highlight?.status(exerciseID: exercise.id, setID: set.id))
                                } else {
                                    SetRow(training: training, exerciseID: exercise.id, set: set, label: exercise.label(of: set, letter: letter), status: highlight?.status(exerciseID: exercise.id, setID: set.id), focused: $focusedWeight, selection: $adjusting, weightInvalid: invalidWeightSet == set.id, valueMorph: valueMorph)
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
                    if dynamicTypeSize.isAccessibilitySize, !draft.exercises.isEmpty {
                        WorkoutProgressRow(draft: draft)
                    }
                }
                // A tap in the list beside the chips puts the adjuster away; the chips' and checks'
                // own buttons still win.
                .modifier(TapToClose(active: adjusting != nil) { $adjusting.select(nil, reduceMotion: reduceMotion) })
                // The adjuster is taller than the bars it replaces: the bottom inset grows with it, and
                // the set being edited scrolls up out from under it, in the same spring. At accessibility
                // sizes it covers much of the screen, so the set goes to the top where it cannot hide
                // under the adjuster; the List ignores its inset when deciding whether to scroll (#274).
                .onChange(of: adjusting) { old, new in
                    guard old == nil, let new else { return }
                    withAnimation(Theme.Motion.adjuster(reduceMotion: reduceMotion)) {
                        rows.scrollTo(new.setID, anchor: dynamicTypeSize.isAccessibilitySize ? .top : nil)
                    }
                }
                .contentMargins(.top, Theme.Space.row, for: .scrollContent)
                .listSectionSpacing(Theme.Space.row)
                .scrollEdgeEffectStyle(.soft, for: .bottom)
                .scrollContentBackground(.hidden)
                .scrollDismissesKeyboard(.interactively)
                .navigationTitle(draft.title)
                .toolbarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItemGroup(placement: .keyboard) {
                        Spacer()
                        Button("Fertig") { focusedWeight = nil }
                            .bold()
                    }
                    ToolbarItem(placement: .topBarLeading) {
                        // Ending early and discarding are different outcomes behind one calm menu,
                        // not a red "Verwerfen" as the loudest thing on the screen (#317).
                        Menu {
                            if draft.exercises.count > 1 {
                                Button("Reihenfolge", systemImage: "arrow.up.arrow.down") { ordering = true }
                            }
                            if draft.openSetCount > 0, draft.canFinish {
                                Button("Training vorzeitig beenden", systemImage: "flag.checkered") { confirmingFinish = true }
                            }
                            // In context, with the same setting as Einstellungen → Training; the
                            // menu Toggle carries its on/off state to VoiceOver on its own.
                            Toggle("Bildschirm im Training an lassen", isOn: $keepScreenOn)
                                .accessibilityIdentifier("workout.keep-screen-on")
                            Divider()
                            Button("Training verwerfen", systemImage: "trash", role: .destructive) { confirmingDiscard = true }
                        } label: {
                            Label("Trainingsoptionen", systemImage: "ellipsis.circle")
                                .labelStyle(.iconOnly)
                                .frame(minWidth: 44, minHeight: 44)
                                .contentShape(Rectangle())
                        }
                        .accessibilityLabel("Trainingsoptionen")
                        .disabled(training.finishing)
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { picking = true } label: {
                            Label("Übung hinzufügen", systemImage: "plus")
                        }
                        .disabled(training.finishing)
                    }
                }
                .modifier(WorkoutControls {
                    BottomBar(training: training, draft: draft, adjusting: $adjusting, invalidWeightSet: $invalidWeightSet, focused: $focusedWeight, valueMorph: valueMorph) { confirmingFinish = true }
                })
                .disabled(training.finishing)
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
                .font(dynamicTypeSize.isAccessibilitySize ? .headline : .title2.bold())
                .foregroundStyle(Color.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            MachineSettingsLine(app: training.app, exerciseID: exercise.exerciseID, name: exercise.name)
        }
    }

    @ViewBuilder private var buttons: some View {
        ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.name, open: open)
        ExerciseMenu(training: training, draft: draft, exercise: exercise)
    }
}

/// The draft has a row the Worker would refuse (#11, #23); finish is blocked until fixed.
private struct DraftValidationWarning: View {
    let problem: WorkoutDraft.ValidationProblem

    var body: some View {
        Label(problem.message, systemImage: "exclamationmark.triangle.fill")
            .typeRole(.footnote)
            .foregroundStyle(Color.danger)
            .listRowBackground(Color.surface)
    }
}

/// Non-blocking: the workout on screen is fine, only the crash copy on disk is stale (#134).
struct DraftSaveWarning: View {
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

/// Inline, non-blocking late Watch connection (#69). The text always names the real Health
/// recorder and says that reconnecting restores controls only, without live pulse; availability
/// is never inferred from missing pulse or WatchConnectivity reachability. A successful launch
/// only opens the watch app and is never labelled as a proven connection.
struct WatchReconnectWarning: View {
    let state: TrainingModel.WatchReconnectState
    let retry: () -> Void

    var body: some View {
        switch state {
        case .none:
            EmptyView()
        case .available:
            row(
                String(localized: "Die Watch hat den Start verpasst. Dieses iPhone zeichnet weiter in Apple Health auf. Erneut verbinden stellt nur die Steuerung her – Puls wird in diesem Training nicht live aufgezeichnet."),
                icon: "applewatch"
            ) {
                retryButton
            }
        case .retrying:
            row(
                String(localized: "Die Watch hat den Start verpasst. Dieses iPhone zeichnet weiter in Apple Health auf. Erneut verbinden stellt nur die Steuerung her – Puls wird in diesem Training nicht live aufgezeichnet."),
                icon: "applewatch"
            ) {
                HStack(spacing: Theme.Space.unit) {
                    ProgressView()
                    Text(String(localized: "Öffne Watch-App …"))
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
                .accessibilityElement(children: .combine)
            }
        case .failed:
            row(
                String(localized: "Die Watch-App konnte nicht geöffnet werden. Das iPhone zeichnet weiter in Apple Health auf – Puls wird in diesem Training nicht live aufgezeichnet. Öffne die Makarra-App auf der Watch manuell; Health-Freigaben gelten nur für künftige Trainings."),
                icon: "exclamationmark.triangle.fill"
            ) {
                retryButton
            }
        case .opened:
            row(
                String(localized: "Watch-App geöffnet. Das iPhone zeichnet weiter in Apple Health auf – Puls wird in diesem Training nicht live aufgezeichnet. Falls die Steuerung fehlt, tippe erneut auf „Watch erneut verbinden“."),
                icon: "checkmark.circle"
            ) {
                retryButton
            }
        }
    }

    private var retryButton: some View {
        Button("Watch erneut verbinden", action: retry)
            .typeRole(.footnote)
    }

    private func row<Accessory: View>(_ text: String, icon: String, @ViewBuilder accessory: () -> Accessory) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack(alignment: .top, spacing: Theme.Space.row) {
                Image(systemName: icon)
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
                Text(text)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            accessory()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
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
            Label("Noch keine Übung", systemImage: AppTab.heute.symbol)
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
        // The gesture stays attached while inactive: adding or removing it changes the List's
        // identity, and a recreated List starts again at the top (#274). While closed it is
        // masked off, so it neither acts nor shows up in the accessibility tree.
        content.gesture(TapGesture().onEnded(close), including: active ? .all : .none)
    }
}

/// How far the workout is, after the last exercise: a plain line, not a second finish button
/// (#317). Finishing lives in the bar once every set is done, and in the options menu early.
private struct WorkoutProgressRow: View {
    let draft: WorkoutDraft
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let total = draft.doneSetCount + draft.openSetCount
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Theme.Space.row))
        Section {
            VStack(spacing: Theme.Space.row) {
                layout {
                    Text("\(draft.doneSetCount) von \(total) Sätzen erledigt")
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                        .fixedSize(horizontal: false, vertical: true)
                    if let start = draft.startedAt {
                        if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                        Label {
                            Text(start, style: .timer)
                                .monospacedDigit()
                                .fixedSize()
                        } icon: {
                            Image(systemName: "stopwatch")
                        }
                        .labelStyle(.titleAndIcon)
                        .font(.system(.headline, design: .rounded))
                        .foregroundStyle(Color.inkSecondary)
                    }
                }
                if total > 0 {
                    ProgressView(value: Double(draft.doneSetCount), total: Double(total))
                        .tint(Color.kraft)
                        .animation(reduceMotion ? nil : Theme.Motion.standard, value: draft.doneSetCount)
                        .accessibilityHidden(true)
                }
            }
            .foregroundStyle(Color.ink)
            .listRowInsets(.horizontal, Theme.Space.unit)
            .listRowInsets(.vertical, Theme.Space.unit)
            .listRowBackground(Color.clear)
        }
    }
}

/// Keep the large controls in their own layout space so the list can scroll every set fully
/// into view above them. At standard sizes the native bottom bar floats over the scroll edge.
private struct WorkoutControls<Bar: View>: ViewModifier {
    @Environment(\.dynamicTypeSize) private var typeSize
    @ViewBuilder let bar: () -> Bar

    func body(content: Content) -> some View {
        if typeSize.isAccessibilitySize {
            VStack(spacing: Theme.Space.unit) {
                content
                bar()
                    .fixedSize(horizontal: false, vertical: true)
            }
        } else {
            content.safeAreaBar(edge: .bottom) { bar() }
        }
    }
}

/// The floating controls above the sets: the countdown with its skip button beside one button
/// that does what `WorkoutDraft.floatingAction` says. Glass, because it is the control layer;
/// the set rows below stay paper. Timer and action share one row, about 1:2 and the same height. A tapped
/// reps or weight chip replaces both with the `SetAdjuster`: in one glass container and with
/// shared glass ids, "Satz erledigt" melts into the adjuster and back.
private struct BottomBar: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    @Binding var adjusting: SetValueSelection?
    @Binding var invalidWeightSet: UUID?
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
                    SetAdjuster(training: training, draft: draft, current: current, selection: $adjusting, focused: focused, invalidWeightSet: $invalidWeightSet, valueMorph: valueMorph)
                        .glassEffectID(GlassID.action, in: glass)
                } else {
                    timerAndAction
                }
            }
            .glassEffectTransition(reduceMotion ? .materialize : .matchedGeometry)
            .padding(.horizontal, Theme.Space.edge)
            .padding(.bottom, Theme.Space.row)
        }
    }

    /// Beside each other where they fit; on a narrow phone or at accessibility sizes the timer
    /// goes above the action, which keeps its full name and set instead of shrinking to an icon
    /// (#313).
    @ViewBuilder private var timerAndAction: some View {
        if dynamicTypeSize.isAccessibilitySize {
            // At AX sizes the timer and the action each get the full width: side by side the
            // countdown would be clipped to its first digits (#313).
            VStack(spacing: Theme.Space.row) {
                timer()
                actionButton()
            }
            .fixedSize(horizontal: false, vertical: true)
        } else {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Theme.Space.cardGap) {
                    timer()
                    actionButton()
                }
                VStack(spacing: Theme.Space.row) {
                    timer()
                    actionButton()
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// The glass the adjuster morphs out of and back into.
    private enum GlassID: Hashable {
        case timer
        case action
    }

    @ViewBuilder
    private func timer() -> some View {
        if let running = draft.stopwatch {
            StopwatchBar(running: running, name: draft.exercises.first { $0.id == running.exerciseID }?.name ?? draft.title)
                .glassEffectID(GlassID.timer, in: glass)
        } else if let endsAt = draft.rest.endsAt, endsAt > Date() {
            RestBar(endsAt: endsAt, total: draft.rest.total, interval: draft.rest.isInterval) {
                Task { await training.skipRest() }
            }
            .glassEffectID(GlassID.timer, in: glass)
        }
    }

    /// Nothing to do (an empty workout, only warm-ups done) shows no action at all (#317).
    @ViewBuilder private func actionButton() -> some View {
        let action = draft.floatingAction
        if action != .none {
            Button {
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
                        FloatingLabel(action: action)
                            .multilineTextAlignment(.center)
                    }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .buttonBorderShape(.roundedRectangle(radius: Theme.Radius.card))
            .controlSize(.large)
            .tint(Color.kraftFill)
            .disabled(training.finishing)
            .glassEffectID(GlassID.action, in: glass)
            .accessibilityLabel(accessibilityLabel(action))
        }
    }

    private func accessibilityLabel(_ action: FloatingAction) -> String {
        switch action {
        case .completeNext(_, let label): String(localized: "\(label) erledigen")
        case .startStopwatch(_, let label): String(localized: "\(label) starten")
        case .stopStopwatch: String(localized: "Stoppuhr stoppen")
        case .finish: String(localized: "Training beenden")
        case .none: String(localized: "Training beenden")
        }
    }
}

/// The button's title, with the set it acts on underneath. The set number stays on one line
/// ("Satz 2", never "Satz" alone) and the subtitle is opaque white on the kraft fill (#313).
private struct FloatingLabel: View {
    let action: FloatingAction
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        switch action {
        case .completeNext(_, let label):
            titled(String(localized: "Satz erledigt"), label)
        case .startStopwatch(_, let label):
            titled(String(localized: "Start"), label)
        case .stopStopwatch:
            Text("Stopp").lineLimit(2)
        case .finish:
            Text("Training beenden").lineLimit(2)
        case .none:
            EmptyView()
        }
    }

    private func titled(_ title: String, _ label: String) -> some View {
        // One Text node, not two: the set line stays with its title for VoiceOver and for the
        // Dynamic Type audit, which reads each text node on its own. The footnote keeps the
        // bar under 80 pt at the default size.
        var head = AttributedString(title + "\n")
        head.font = typeSize.isAccessibilitySize ? .subheadline.bold() : .headline
        var tail = AttributedString(keepingSetNumberTogether(label))
        tail.font = .footnote
        return Text(head + tail)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(.white)
    }

    /// A line break between "Satz" and its number would split the set from its name.
    private func keepingSetNumberTogether(_ label: String) -> String {
        label
            .replacingOccurrences(of: "Satz ", with: "Satz\u{00A0}")
            .replacingOccurrences(of: "Aufwärmen ", with: "Aufwärmen\u{00A0}")
            .replacingOccurrences(of: "Intervall ", with: "Intervall\u{00A0}")
    }
}

/// The running stopwatch beside the floating button, which shows "Stopp": the time counting up
/// and the target.
private struct StopwatchBar: View {
    let running: WorkoutDraft.Stopwatch
    let name: String

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Stoppuhr")
                .font(.footnote)
                .foregroundStyle(Color.inkSecondary)
            time
            Text(running.targetS.map { String(localized: "\(name) · Ziel \(HoldFormat.duration($0))") } ?? name)
                .font(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .lineLimit(2)
        }
        .padding(.horizontal, Theme.Space.row)
        .padding(.vertical, Theme.Space.row)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glassEffect(.regular, in: .rect(cornerRadius: Theme.Radius.control))
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Stoppuhr")
    }

    private var time: some View {
        Text(running.startedAt, style: .timer)
            .font(.system(.title2, design: .rounded, weight: .bold))
            .monospacedDigit()
            .lineLimit(1)
            .fixedSize()
            .foregroundStyle(Color.ink)
    }
}

/// The rest or interval countdown with its skip button: "Pause" or "Ausdauer" over the time, the
/// skip as its own 44 × 44 pt button. The word says which timer runs, so "9:56 ⏭" no longer
/// leaves it to guess (#313).
private struct RestBar: View {
    let endsAt: Date
    let total: TimeInterval
    let interval: Bool
    let skip: () -> Void
    @ScaledMetric(relativeTo: .body) private var titleHeight: CGFloat = 22
    @ScaledMetric(relativeTo: .body) private var titleWidth: CGFloat = 72
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        HStack(spacing: Theme.Space.row) {
            if dynamicTypeSize.isAccessibilitySize {
                Image(systemName: interval ? "figure.run" : "timer")
                    .font(.title2)
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
                time
                    .layoutPriority(1)
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    title
                    time
                }
            }
            Spacer(minLength: 0)
            skipButton
        }
        .padding(.horizontal, Theme.Space.row)
        .padding(.vertical, Theme.Space.unit)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .glassEffect(.regular, in: .rect(cornerRadius: Theme.Radius.control))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(interval ? "Ausdauer" : "Pause")
        .accessibilityIdentifier("workout.rest-controls")
    }

    /// Drawn, not a Text: the tile names the timer for VoiceOver, and the Dynamic Type audit
    /// reads the visible word as unscalable although it scales.
    private var title: some View {
        Canvas { context, size in
            let word = Text(interval ? "Ausdauer" : "Pause")
                .font(.body)
                .foregroundStyle(Color.inkSecondary)
            context.draw(context.resolve(word), at: CGPoint(x: 0, y: size.height / 2), anchor: .leading)
        }
        .frame(width: titleWidth, height: titleHeight)
        .accessibilityHidden(true)
    }

    private var skipButton: some View {
        Button(action: skip) {
            Image(systemName: "forward.end.fill")
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(interval ? Color.radInk : Color.kraftInk)
        .accessibilityLabel(interval ? "Ausdauer beenden" : "Pause überspringen")
    }

    private var start: Date { endsAt.addingTimeInterval(-total) }

    private var time: some View {
        Text(timerInterval: start...endsAt, countsDown: true)
            .font(.title3.weight(.semibold))
            .monospacedDigit()
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .foregroundStyle(Color.ink)
            // At AX sizes the bar grows up under the tab bar's glass; an opaque pad keeps the
            // countdown legible there instead of blending into the blur.
            .padding(.horizontal, dynamicTypeSize.isAccessibilitySize ? Theme.Space.unit : 0)
            .background {
                if dynamicTypeSize.isAccessibilitySize {
                    Capsule().fill(Color.surface)
                }
            }
            .accessibilityIdentifier("workout.rest-countdown")
    }
}
