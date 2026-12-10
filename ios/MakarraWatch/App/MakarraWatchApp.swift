import HealthKit
import SwiftUI
import WatchKit

@main
struct MakarraWatchApp: App {
    @WKApplicationDelegateAdaptor private var delegate: WatchAppDelegate
    @State private var model: WatchWorkoutModel

    init() {
        let channel = SystemWatchChannel.shared
        _model = State(initialValue: WatchWorkoutModel(
            channel: channel, haptic: { WKInterfaceDevice.current().play(.notification) }, health: WatchAppDelegate.health
        ))
        channel.activate()
    }

    var body: some Scene {
        WindowGroup {
            WorkoutRoot(model: model)
                .task { await SystemWatchRecorder.shared.requestAccess() }
        }
    }
}

/// HealthKit wakes the app here: `startWatchApp` on the phone, or a session that outlived a crash.
final class WatchAppDelegate: NSObject, WKApplicationDelegate {
    @MainActor static let health = WatchHealth(recorder: SystemWatchRecorder.shared)

    func handle(_ workoutConfiguration: HKWorkoutConfiguration) {
        Task { @MainActor in Self.health.startRequested() }
    }

    func handleActiveWorkoutRecovery() {
        Task { @MainActor in Self.health.recover() }
    }
}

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
                    switch screen {
                    case .startOnPhone: StartOnPhoneView()
                    case .set(let snapshot, let set): SetView(model: model, snapshot: snapshot, set: set)
                    case .stopwatch(_, let running): StopwatchView(model: model, running: running)
                    case .rest(let snapshot, let end): RestView(model: model, snapshot: snapshot, endsAt: end)
                    case .done(let snapshot): DoneView(model: model, snapshot: snapshot) { confirmingFinish = true }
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
        case .set, .stopwatch, .rest: true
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

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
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
                Spacer(minLength: 0)
            } else if reduced {
                Text(summary)
                    .font(.title3.monospacedDigit())
            } else {
                HStack(spacing: 6) {
                    value(.reps, text: String(localized: "\(model.reps) Wdh."), label: String(localized: "Wiederholungen"))
                        .digitalCrownRotation(repsBinding, from: 0, through: 999, by: 1, sensitivity: .low)
                    value(.weight, text: weightText, label: String(localized: "Gewicht"))
                        .digitalCrownRotation(weightBinding, from: 0, through: 1000, by: WatchWorkoutModel.weightStep, sensitivity: .medium)
                }
            }
            if !reduced {
                Button(set.usesStopwatch ? String(localized: "Start") : String(localized: "Erledigt"), action: model.complete)
                    .buttonStyle(.borderedProminent)
                    .tint(.kraft)
                    .accessibilityHint(set.usesStopwatch
                        ? String(localized: "Stoppuhr für \(set.heading) starten")
                        : String(localized: "\(set.label) \(set.heading) abhaken"))
            }
        }
        .onAppear { focus = .reps }
    }

    private var weightText: String {
        model.weightKg.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(0...1)))) kg") }
            ?? String(localized: "Körper")
    }

    private var summary: String {
        String(localized: "\(model.reps) × \(weightText)")
    }

    private var repsBinding: Binding<Double> {
        Binding(get: { Double(model.reps) }, set: { model.setReps(Int($0.rounded())) })
    }

    private var weightBinding: Binding<Double> {
        Binding(get: { model.weightKg ?? 0 }, set: { model.setWeight(($0 / WatchWorkoutModel.weightStep).rounded() * WatchWorkoutModel.weightStep) })
    }

    private func value(_ field: Field, text: String, label: String) -> some View {
        Text(text)
            .font(.title3.monospacedDigit())
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 6)
            .background(RoundedRectangle(cornerRadius: 8).strokeBorder(focus == field ? Color.kraft : .secondary.opacity(0.4), lineWidth: 2))
            .focusable()
            .focused($focus, equals: field)
            .onTapGesture { focus = field }
            .accessibilityElement()
            .accessibilityLabel(label)
            .accessibilityValue(text)
            .accessibilityHint(String(localized: "Mit der Krone ändern"))
            .accessibilityAdjustableAction { direction in
                let step = direction == .increment ? 1.0 : -1.0
                switch field {
                case .reps: model.setReps(model.reps + Int(step))
                case .weight: model.setWeight((model.weightKg ?? 0) + step * WatchWorkoutModel.weightStep)
                }
            }
    }
}

/// The phone's stopwatch counting up; "Stopp" writes the time into the set and starts its rest.
struct StopwatchView: View {
    let model: WatchWorkoutModel
    let running: WatchStopwatch
    @Environment(\.isLuminanceReduced) private var reduced

    var body: some View {
        VStack(spacing: 6) {
            Text(running.heading)
                .font(.footnote)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(timerInterval: running.startedAt...running.startedAt.addingTimeInterval(36_000), countsDown: false)
                .font(.system(size: 44, weight: .semibold).monospacedDigit())
                .foregroundStyle(reduced ? .secondary : Color.kraft)
                .accessibilityLabel(String(localized: "Stoppuhr"))
            if let target = running.targetS {
                Text(String(localized: "Ziel \(WatchStopwatch.clock(target))"))
                    .font(.footnote.monospacedDigit())
            }
            HeartRateLabel(text: model.heartRate)
            if !reduced {
                Button(String(localized: "Stopp"), action: model.complete)
                    .buttonStyle(.borderedProminent)
                    .tint(.kraft)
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
        VStack(spacing: 6) {
            Text("Pause")
                .font(.footnote)
                .foregroundStyle(.secondary)
            Text(timerInterval: Date.now...endsAt, countsDown: true)
                .font(.system(size: 44, weight: .semibold).monospacedDigit())
                .foregroundStyle(reduced ? .secondary : Color.kraft)
                .accessibilityLabel(String(localized: "Pause"))
            HeartRateLabel(text: model.heartRate)
            if let next = snapshot.next {
                Text(String(localized: "Danach: \(next.heading)"))
                    .font(.footnote)
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
            }
            if !reduced {
                Button(String(localized: "Überspringen"), action: model.skipRest)
            }
        }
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
                    FinishButton(model: model, confirm: confirmFinish)
                        .buttonStyle(.borderedProminent)
                        .tint(.kraft)
                }
            }
        }
    }
}
