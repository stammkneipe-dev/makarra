import ActivityKit
import SwiftUI
import WidgetKit

struct RestLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RestActivityAttributes.self) { context in
            RestActivityContent(state: context.state, stale: context.isStale)
                .activityBackgroundTint(Color.surface)
                .activitySystemActionForegroundColor(Color.kraftInk)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: "dumbbell.fill")
                        .foregroundStyle(Color.kraft)
                        .accessibilityHidden(true)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    RestCountdown(state: context.state, stale: context.isStale, short: false)
                        .font(.system(.title2, design: .rounded, weight: .semibold).monospacedDigit())
                        .foregroundStyle(Color.kraft)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(nextLine(context.state))
                        .font(.headline)
                        .lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text(progress(context.state))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Spacer()
                        if isRunning(context.state, stale: context.isStale), context.state.stopwatchStartedAt == nil {
                            Button(intent: SkipRestIntent(workoutID: context.state.workoutID, expectedRestEndsAt: context.state.restEndsAt)) {
                                Text("Überspringen")
                            }
                            .tint(Color.kraft)
                        }
                    }
                }
            } compactLeading: {
                Image(systemName: "dumbbell.fill")
                    .foregroundStyle(Color.kraft)
                    .accessibilityHidden(true)
            } compactTrailing: {
                // A timer Text claims all the width it is offered, so neither a fixed frame
                // (truncated to "1:…") nor fixedSize (blew the island up, empty) works. A hidden
                // placeholder in the same font sizes the slot; the countdown draws over it.
                Text(compactPlaceholder(context.state))
                    .hidden()
                    .overlay(alignment: .trailing) {
                        RestCountdown(state: context.state, stale: context.isStale, short: true)
                    }
                    .font(.body.monospacedDigit())
                    .foregroundStyle(Color.kraft)
                    .dynamicTypeSize(...DynamicTypeSize.large)
            } minimal: {
                Image(systemName: context.state.stopwatchStartedAt == nil ? "timer" : "stopwatch")
                    .foregroundStyle(Color.kraft)
                    .accessibilityLabel(context.state.stopwatchStartedAt == nil ? "Pause" : "Stoppuhr")
            }
            .keylineTint(Color.kraft)
        }
        // .small is the Apple Watch Smart Stack (and CarPlay); without it the watch shrinks the lock screen view.
        .supplementalActivityFamilies([.small])
    }
}

/// Picks the layout for the family the system asks for: lock screen (.medium) or Smart Stack (.small).
private struct RestActivityContent: View {
    let state: RestActivityAttributes.ContentState
    let stale: Bool
    @Environment(\.activityFamily) private var family

    var body: some View {
        switch family {
        case .small: SmallRest(state: state, stale: stale)
        case .medium: LockScreenRest(state: state, stale: stale)
        @unknown default: LockScreenRest(state: state, stale: stale)
        }
    }
}

/// Watch Smart Stack: the countdown as the largest element, exercise and progress below. No button,
/// because the watch runs SkipRestIntent nowhere; a tap opens the iPhone app's activity.
private struct SmallRest: View {
    let state: RestActivityAttributes.ContentState
    let stale: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 4) {
                Image(systemName: "dumbbell.fill")
                    .accessibilityHidden(true)
                Text(phase(state, stale: stale))
            }
            .font(.caption2.weight(.semibold))
            .foregroundStyle(Color.kraftInk)
            RestCountdown(state: state, stale: stale, short: false)
                .multilineTextAlignment(.leading)
                .font(.system(size: 34, weight: .bold, design: .rounded).monospacedDigit())
                .foregroundStyle(Color.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            Text(nextLine(state))
                .font(.caption2)
                .foregroundStyle(Color.inkSecondary)
                .lineLimit(1)
            Text(progress(state))
                .font(.caption2)
                .foregroundStyle(Color.inkSecondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
    }
}

private func isRunning(_ state: RestActivityAttributes.ContentState, stale: Bool) -> Bool {
    if state.stopwatchStartedAt != nil { return true }
    guard let end = state.restEndsAt else { return false }
    return !stale && end > Date()
}

/// "Als Nächstes: B1 Rudern" inside a superset (ADR-012), else the exercise name as before.
private func nextLine(_ state: RestActivityAttributes.ContentState) -> String {
    guard let label = state.nextLabel else { return state.exerciseName }
    return String(localized: "Als Nächstes: \(label) \(state.exerciseName)")
}

private func progress(_ state: RestActivityAttributes.ContentState) -> String {
    String(localized: "\(state.setsDone) von \(state.setsTotal) Sätzen")
}

/// The widest text the compact slot shows: the countdown at its start, or "Los" once it ends. A
/// stopwatch reserves the width of its target, at least ten minutes.
private func compactPlaceholder(_ state: RestActivityAttributes.ContentState) -> String {
    if state.stopwatchStartedAt != nil { return (state.stopwatchTargetS ?? 0) >= 3600 ? "0:00:00" : "00:00" }
    return state.restSeconds >= 600 ? "00:00" : "0:00"
}

/// "Pause", "Ausdauer", or "Stoppuhr" while something runs, else "Weiter".
private func phase(_ state: RestActivityAttributes.ContentState, stale: Bool) -> String {
    guard isRunning(state, stale: stale) else { return String(localized: "Weiter") }
    if state.stopwatchStartedAt != nil { return String(localized: "Stoppuhr") }
    return state.interval ? String(localized: "Ausdauer") : String(localized: "Pause")
}

private struct RestCountdown: View {
    let state: RestActivityAttributes.ContentState
    let stale: Bool
    let short: Bool

    var body: some View {
        if let range = state.stopwatchRange {
            // Counts up; the system ticks it, so a running stopwatch needs no updates (issue #93).
            Text(timerInterval: range, countsDown: false)
                .multilineTextAlignment(.trailing)
        } else if isRunning(state, stale: stale), let start = state.restStartsAt, let end = state.restEndsAt, start <= end {
            Text(timerInterval: start...end, countsDown: true)
                .multilineTextAlignment(.trailing)
        } else {
            Text(short ? "Los" : (state.interval ? "Zeit um" : "Pause vorbei"))
        }
    }
}

private struct LockScreenRest: View {
    let state: RestActivityAttributes.ContentState
    let stale: Bool

    var body: some View {
        HStack(alignment: .center, spacing: 16) {
            VStack(alignment: .leading, spacing: 4) {
                Text(phase(state, stale: stale))
                    .font(.caption)
                    .foregroundStyle(Color.inkSecondary)
                Text(nextLine(state))
                    .font(.headline)
                    .foregroundStyle(Color.ink)
                    .lineLimit(2)
                Text(progress(state))
                    .font(.subheadline)
                    .foregroundStyle(Color.inkSecondary)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 8) {
                RestCountdown(state: state, stale: stale, short: false)
                    .font(.system(size: 40, weight: .bold, design: .rounded).monospacedDigit())
                    .foregroundStyle(Color.kraft)
                if isRunning(state, stale: stale), state.stopwatchStartedAt == nil {
                    Button(intent: SkipRestIntent(workoutID: state.workoutID, expectedRestEndsAt: state.restEndsAt)) {
                        Text("Überspringen")
                    }
                    .buttonStyle(.bordered)
                    .tint(Color.kraftInk)
                }
            }
        }
        .padding(16)
    }
}
