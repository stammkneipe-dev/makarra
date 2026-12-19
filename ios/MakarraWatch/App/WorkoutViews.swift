import SwiftUI

/// The current heart rate while the watch records, nothing otherwise.
struct HeartRateLabel: View {
    let text: String?

    var body: some View {
        if let text {
            Label(text, systemImage: "heart.fill")
                .font(.footnote.monospacedDigit())
                .foregroundStyle(.red)
                .accessibilityLabel(String(localized: "Puls \(text)"))
        }
    }
}

struct WorkoutRoot: View {
    let model: WatchWorkoutModel
    @State private var confirmingFinish = false

    var body: some View {
        NavigationStack {
            // Ticks once a second, so the screen leaves the rest at its end without a new snapshot.
            TimelineView(.periodic(from: .now, by: 1)) { timeline in
                let screen = model.screen(at: timeline.date)
                VStack(spacing: 2) {
                    if model.disconnected(at: timeline.date) {
                        OfflineBanner()
                    }
                    if model.finishFailed {
                        FinishFailedBanner()
                    }
                    switch screen {
                    case .startOnPhone: StartOnPhoneView()
                    case .set(let snapshot, let set): SetView(model: model, snapshot: snapshot, set: set)
                    case .stopwatch(_, let running): StopwatchView(model: model, running: running)
                    case .rest(let snapshot, let end): RestView(model: model, snapshot: snapshot, endsAt: end)
                    case .done(let snapshot): DoneView(model: model, snapshot: snapshot) { confirmingFinish = true }
                    case .waiting(let snapshot, let remaining):
                        WaitingView(model: model, snapshot: snapshot, remaining: remaining) { confirmingFinish = true }
                    case .saving: SavingView()
                    }
                }
                .toolbar {
                    if screen.offersFinishInToolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            FinishButton(model: model, iconOnly: true) { confirmingFinish = true }
                        }
                    }
                }
            }
        }
        // Always asked first, as on the phone (#227): a raised wrist must not end the workout.
        .alert("Training beenden?", isPresented: $confirmingFinish) {
            Button("Weiter", role: .cancel) {}
            Button("Beenden", action: model.finish)
        }
        // watchOS is always dark and the system clock draws white: a paper background would hide it.
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private extension WatchWorkoutModel.Screen {
    /// The running workout's screens; the done screen has the button in its body.
    var offersFinishInToolbar: Bool {
        switch self {
        case .set, .stopwatch, .rest, .waiting: true
        case .startOnPhone, .done, .saving: false
        }
    }
}

/// "Training beenden", off until a work set is done, like the phone's button (#137).
struct FinishButton: View {
    let model: WatchWorkoutModel
    var iconOnly = false
    let confirm: () -> Void

    var body: some View {
        Button(action: confirm) {
            if iconOnly {
                Image(systemName: "flag.checkered")
            } else {
                Text("Training beenden")
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .multilineTextAlignment(.center)
            }
        }
        .disabled(!model.canFinish)
        .accessibilityLabel(String(localized: "Training beenden"))
        .accessibilityHint(model.canFinish ? String(localized: "Fragt vorher nach") : String(localized: "Erst nach einem erledigten Satz"))
    }
}

/// The finish is on its way; the watch saves its Health workout once the phone says `.saved`.
struct SavingView: View {
    var body: some View {
        VStack(spacing: 8) {
            ProgressView()
            Text("Wird auf dem iPhone gespeichert")
                .font(.headline)
                .multilineTextAlignment(.center)
        }
        .padding()
        .accessibilityElement(children: .combine)
    }
}

/// The phone's POST failed definitively; the save is over and can be retried (#19).
struct FinishFailedBanner: View {
    var body: some View {
        Label(String(localized: "Speichern fehlgeschlagen"), systemImage: "exclamationmark.triangle.fill")
            .font(.caption2)
            .foregroundStyle(.orange)
            .lineLimit(2)
            .minimumScaleFactor(0.8)
    }
}

/// Taps the phone has not confirmed for a while; the watch keeps counting them.
struct OfflineBanner: View {
    var body: some View {
        Label(String(localized: "Nicht verbunden – Sätze werden nachgereicht"), systemImage: "iphone.slash")
            .font(.caption2)
            .foregroundStyle(.secondary)
            .lineLimit(2)
            .minimumScaleFactor(0.8)
    }
}

struct StartOnPhoneView: View {
    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: "iphone")
                .font(.title2)
                .foregroundStyle(Color.kraft)
                .accessibilityHidden(true)
            Text("Starte das Training auf dem iPhone.")
                .font(.headline)
                .multilineTextAlignment(.center)
        }
        .padding()
    }
}

private enum Field: Hashable {
    case reps
    case weight
}

struct SetView: View {
    let model: WatchWorkoutModel
    let snapshot: WatchSnapshot
    let set: WatchSnapshot.NextSet
    @FocusState private var focus: Field?
    @Environment(\.isLuminanceReduced) private var reduced
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                Text(set.heading)
                    .font(.headline)
                    .lineLimit(2)
                    .minimumScaleFactor(0.7)
                Text(set.warmup ? String(localized: "\(set.label) · Aufwärmen") : set.label)
                    .font(.footnote)
                    .foregroundStyle(set.warmup ? Color.kraft : .secondary)
                HeartRateLabel(text: model.heartRate)
                if set.usesStopwatch {
                    if let target = set.targetS {
                        Text(String(localized: "Ziel \(WatchStopwatch.clock(target))"))
                            .font(.title3.monospacedDigit())
                    }
                } else if reduced {
                    Text(summary)
                        .font(.title3.monospacedDigit())
                } else {
                    fields
                }
                if !reduced {
                    Button(action: model.complete) {
                        Text(set.usesStopwatch ? String(localized: "Start") : String(localized: "Erledigt"))
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .multilineTextAlignment(.center)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(.kraftFill)
                    .accessibilityHint(set.usesStopwatch
                        ? String(localized: "Stoppuhr für \(set.heading) starten")
                        : String(localized: "\(set.label) \(set.heading) abhaken"))
                }
            }
        }
        .onAppear { focus = .reps }
        // A new set starts with a clear focus, as the first one does (#315).
        .onChange(of: set.target) { focus = .reps }
        // Once the rest screen replaces this one, the crown must not edit the set any more.
        .onDisappear { focus = nil }
    }

    /// Both fields side by side while they fit; stacked at accessibility text sizes (#315).
    @ViewBuilder private var fields: some View {
        if typeSize.isAccessibilitySize {
            VStack(spacing: 6) { repsField; weightField }
        } else {
            HStack(spacing: 6) { repsField; weightField }
        }
    }

    private var repsField: some View {
        value(.reps, text: String(localized: "\(model.reps) Wdh."), label: String(localized: "Wiederholungen"))
            .digitalCrownRotation(
                repsBinding,
                from: Double(SetLimits.reps.lowerBound),
                through: Double(SetLimits.reps.upperBound),
                by: 1,
                sensitivity: .low
            )
    }

    private var weightField: some View {
        value(.weight, text: WatchWeight.text(model.weightKg), label: String(localized: "Gewicht"))
            .digitalCrownRotation(
                weightBinding,
                from: SetLimits.weightKg.lowerBound,
                through: SetLimits.weightKg.upperBound,
                by: WatchWorkoutModel.weightStep,
                sensitivity: .medium
            )
    }

    private var weightText: String { WatchWeight.text(model.weightKg) }

    private var summary: String {
        String(localized: "\(model.reps) × \(weightText)")
    }

    private var repsBinding: Binding<Double> {
        Binding(get: { Double(model.reps) }, set: { model.setReps(Int($0.rounded())) })
    }

    private var weightBinding: Binding<Double> {
        Binding(get: { model.weightKg ?? 0 }, set: { model.setWeight($0) })
    }

    private func value(_ field: Field, text: String, label: String) -> some View {
        HStack(spacing: 2) {
            // The crown marks the field it turns; the border does too, in grayscale (#315).
            Image(systemName: "digitalcrown.horizontal.arrow.clockwise")
                .font(.caption2)
                .opacity(focus == field ? 1 : 0)
                .accessibilityHidden(true)
            Text(text)
                .font(.title3.monospacedDigit())
                .lineLimit(1)
                .minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity, minHeight: 44)
        .padding(.horizontal, 4)
        .background(RoundedRectangle(cornerRadius: 8)
            .strokeBorder(focus == field ? Color.kraft : .secondary.opacity(0.4), lineWidth: focus == field ? 2 : 1))
        .contentShape(Rectangle())
        .focusable()
        .focused($focus, equals: field)
        .onTapGesture { focus = field }
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue(text)
        .accessibilityHint(String(localized: "Mit der Krone ändern"))
        .accessibilityAddTraits(focus == field ? .isSelected : [])
        .accessibilityAdjustableAction { direction in
            let step = direction == .increment ? 1.0 : -1.0
            switch field {
            case .reps: model.setReps(model.reps + Int(step))
            case .weight: model.stepWeight(by: step)
            }
        }
    }
}

/// The ticking time of a rest or stopwatch, scaled with Dynamic Type (#319). VoiceOver reads the
/// kind and the current time when focused; `updatesFrequently` keeps the per-second changes from
/// interrupting it.
private struct WatchTimer: View {
    let interval: ClosedRange<Date>
    let countsDown: Bool
    let label: String
    @ScaledMetric(relativeTo: .largeTitle) private var size: CGFloat = 44

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { timeline in
            Text(timerInterval: interval, countsDown: countsDown)
                .font(.system(size: size, weight: .semibold).monospacedDigit())
                .accessibilityElement()
                .accessibilityLabel(label)
                .accessibilityValue(WatchStopwatch.clock(seconds(at: timeline.date)))
                .accessibilityAddTraits(.updatesFrequently)
        }
    }

    private func seconds(at date: Date) -> Int {
        let raw = countsDown
            ? interval.upperBound.timeIntervalSince(date)
            : date.timeIntervalSince(interval.lowerBound)
        // A countdown rounds up like the shown timer; an elapsed time rounds down.
        return Int(max(0, raw).rounded(countsDown ? .up : .down))
    }
}

/// The phone's stopwatch counting up; "Stopp" writes the time into the set and starts its rest.
struct StopwatchView: View {
    let model: WatchWorkoutModel
    let running: WatchStopwatch
    @Environment(\.isLuminanceReduced) private var reduced

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                Text(running.heading)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                WatchTimer(interval: running.startedAt...running.startedAt.addingTimeInterval(36_000),
                           countsDown: false, label: String(localized: "Stoppuhr"))
                    .foregroundStyle(reduced ? .secondary : Color.kraft)
                if let target = running.targetS {
                    Text(String(localized: "Ziel \(WatchStopwatch.clock(target))"))
                        .font(.footnote.monospacedDigit())
                }
                HeartRateLabel(text: model.heartRate)
                if !reduced {
                    Button(action: model.complete) {
                        Text(String(localized: "Stopp"))
                            .frame(maxWidth: .infinity, minHeight: 44)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(.kraftFill)
                }
            }
        }
    }
}

struct RestView: View {
    let model: WatchWorkoutModel
    let snapshot: WatchSnapshot
    let endsAt: Date
    @Environment(\.isLuminanceReduced) private var reduced

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                Text("Pause")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                WatchTimer(interval: countdown, countsDown: true, label: String(localized: "Pause"))
                    .foregroundStyle(reduced ? .secondary : Color.kraft)
                HeartRateLabel(text: model.heartRate)
                if let next = snapshot.next {
                    Text(String(localized: "Danach: \(next.heading)"))
                        .font(.footnote)
                        .lineLimit(2)
                        .multilineTextAlignment(.center)
                }
                if !reduced {
                    Button(action: model.skipRest) {
                        Text(String(localized: "Überspringen"))
                            .frame(maxWidth: .infinity, minHeight: 44)
                    }
                }
            }
        }
    }

    /// Never an inverted range, even in the second the rest runs out.
    private var countdown: ClosedRange<Date> {
        let now = Date.now
        return min(now, endsAt)...endsAt
    }
}

struct DoneView: View {
    let model: WatchWorkoutModel
    let snapshot: WatchSnapshot
    let confirmFinish: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                Image(systemName: "checkmark.circle")
                    .font(.title)
                    .foregroundStyle(Color.kraft)
                    .accessibilityHidden(true)
                Text("Alle Sätze erledigt")
                    .font(.headline)
                if snapshot.workSetsDone == nil {
                    // A phone from before #223 ignores a finish from the watch.
                    Text(String(localized: "Beende das Training auf dem iPhone."))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                } else {
                    if snapshot.finishFailed == true {
                        Text(String(localized: "Speichern fehlgeschlagen"))
                            .font(.footnote)
                            .foregroundStyle(.orange)
                            .multilineTextAlignment(.center)
                    }
                    FinishButton(model: model, confirm: confirmFinish)
                        .buttonStyle(.borderedProminent)
                        .tint(.kraftFill)
                }
            }
        }
    }
}

/// The projected open sets ran out before `setsDone` reached `setsTotal`; the phone must
/// reconnect to confirm the rest instead of showing "done" with sets still open (#21).
struct WaitingView: View {
    let model: WatchWorkoutModel
    let snapshot: WatchSnapshot
    let remaining: Int
    let confirmFinish: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                Image(systemName: "iphone.slash")
                    .font(.title2)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                Text(String(localized: "Nicht verbunden – \(remaining) Sätze offen"))
                    .font(.headline)
                    .multilineTextAlignment(.center)
                    .minimumScaleFactor(0.7)
                if snapshot.workSetsDone != nil {
                    FinishButton(model: model, confirm: confirmFinish)
                        .buttonStyle(.borderedProminent)
                        .tint(.kraftFill)
                }
            }
            .padding()
        }
    }
}
