import ActivityKit
import SwiftUI
import WidgetKit

struct RestLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RestActivityAttributes.self) { context in
            LockScreenRest(state: context.state, stale: context.isStale)
                .activityBackgroundTint(WidgetPalette.surface)
                .activitySystemActionForegroundColor(WidgetPalette.kraft)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: "dumbbell.fill")
                        .foregroundStyle(WidgetPalette.kraft)
                        .accessibilityHidden(true)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    RestCountdown(state: context.state, stale: context.isStale, short: false)
                        .font(.system(.title2, design: .rounded, weight: .semibold).monospacedDigit())
                        .foregroundStyle(WidgetPalette.kraft)
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(context.state.exerciseName)
                        .font(.headline)
                        .lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack {
                        Text(progress(context.state))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Spacer()
                        if isRunning(context.state, stale: context.isStale) {
                            Button(intent: SkipRestIntent()) {
                                Text("Überspringen")
                            }
                            .tint(WidgetPalette.kraft)
                        }
                    }
                }
            } compactLeading: {
                Image(systemName: "dumbbell.fill")
                    .foregroundStyle(WidgetPalette.kraft)
                    .accessibilityHidden(true)
            } compactTrailing: {
                RestCountdown(state: context.state, stale: context.isStale, short: true)
                    .font(.body.monospacedDigit())
                    .foregroundStyle(WidgetPalette.kraft)
                    .frame(maxWidth: 48)
            } minimal: {
                Image(systemName: "timer")
                    .foregroundStyle(WidgetPalette.kraft)
                    .accessibilityLabel("Pause")
            }
            .keylineTint(WidgetPalette.kraft)
        }
    }
}

private func isRunning(_ state: RestActivityAttributes.ContentState, stale: Bool) -> Bool {
    guard let end = state.restEndsAt else { return false }
    return !stale && end > Date()
}

private func progress(_ state: RestActivityAttributes.ContentState) -> String {
    "\(state.setsDone) von \(state.setsTotal) Sätzen"
}

private struct RestCountdown: View {
    let state: RestActivityAttributes.ContentState
    let stale: Bool
    let short: Bool

    var body: some View {
        if isRunning(state, stale: stale), let start = state.restStartsAt, let end = state.restEndsAt, start <= end {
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
                Text(isRunning(state, stale: stale) ? (state.interval ? "Ausdauer" : "Pause") : "Weiter")
                    .font(.caption)
                    .foregroundStyle(WidgetPalette.inkSecondary)
                Text(state.exerciseName)
                    .font(.headline)
                    .foregroundStyle(WidgetPalette.ink)
                    .lineLimit(2)
                Text(progress(state))
                    .font(.subheadline)
                    .foregroundStyle(WidgetPalette.inkSecondary)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 8) {
                RestCountdown(state: state, stale: stale, short: false)
                    .font(.system(size: 40, weight: .bold, design: .rounded).monospacedDigit())
                    .foregroundStyle(WidgetPalette.kraft)
                if isRunning(state, stale: stale) {
                    Button(intent: SkipRestIntent()) {
                        Text("Überspringen")
                    }
                    .buttonStyle(.bordered)
                    .tint(WidgetPalette.kraft)
                }
            }
        }
        .padding(16)
    }
}
