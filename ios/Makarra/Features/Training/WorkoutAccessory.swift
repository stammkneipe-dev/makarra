import SwiftUI

/// What the accessory above the tab bar shows while a workout runs: the exercise with the next
/// open set, and the rest or cardio countdown while one runs. Built from the draft alone; the
/// countdown text ticks by itself, so the model sends no updates while it runs.
struct WorkoutAccessoryContent: Equatable {
    enum Countdown: Equatable {
        case rest(ClosedRange<Date>)
        case cardio(ClosedRange<Date>)
        /// A time or cardio set on the stopwatch, counting up from the range's start (issue #93).
        case stopwatch(ClosedRange<Date>)

        var range: ClosedRange<Date> {
            switch self {
            case .rest(let range), .cardio(let range), .stopwatch(let range): range
            }
        }

        var label: String {
            switch self {
            case .rest: String(localized: "Pause")
            case .cardio: String(localized: "Ausdauer")
            case .stopwatch: String(localized: "Stoppuhr")
            }
        }

        var countsDown: Bool {
            if case .stopwatch = self { false } else { true }
        }
    }

    /// Shown when no exercise has an open set left, or none was added yet.
    static let runningTitle = String(localized: "Training läuft")

    let title: String
    let countdown: Countdown?

    init(draft: WorkoutDraft, now: Date) {
        title = draft.nextSetName ?? Self.runningTitle
        if let running = draft.stopwatch {
            countdown = .stopwatch(running.startedAt...running.startedAt.addingTimeInterval(RestActivityAttributes.ContentState.stopwatchLimit))
        } else if let end = draft.rest.endsAt, end > now {
            let range = end.addingTimeInterval(-draft.rest.total)...end
            countdown = draft.rest.isInterval ? .cardio(range) : .rest(range)
        } else {
            countdown = nil
        }
    }
}

/// The running workout on every tab but Kraft. Tapping it opens the live training. Inline, beside
/// the minimized tab bar, it shows only the countdown, or the title when none runs.
struct WorkoutAccessory: View {
    let content: WorkoutAccessoryContent
    let open: () -> Void
    @Environment(\.tabViewBottomAccessoryPlacement) private var placement

    var body: some View {
        Button(action: open) {
            HStack(spacing: Theme.Space.cardGap) {
                Image(systemName: isCardio ? "figure.rower" : "dumbbell.fill")
                    .foregroundStyle(tint)
                    .accessibilityHidden(true)
                if placement == .inline {
                    if let countdown = content.countdown {
                        timer(countdown)
                    } else {
                        title
                    }
                } else {
                    VStack(alignment: .leading, spacing: 0) {
                        title
                        if let countdown = content.countdown {
                            Text(countdown.label)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    Spacer(minLength: Theme.Space.row)
                    if let countdown = content.countdown {
                        timer(countdown)
                    }
                }
            }
            .padding(.horizontal, Theme.Space.cardPad)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityHint("Öffnet das Training")
        // The accessory has the tab bar's fixed height; beyond this size the text would be cut.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private var isCardio: Bool {
        if case .cardio = content.countdown { true } else { false }
    }

    private var tint: Color { isCardio ? Color.radInk : Color.kraftInk }

    private var title: some View {
        Text(content.title)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(.primary)
            .lineLimit(1)
    }

    private func timer(_ countdown: WorkoutAccessoryContent.Countdown) -> some View {
        Text(timerInterval: countdown.range, countsDown: countdown.countsDown)
            .font(.system(.body, design: .rounded, weight: .semibold).monospacedDigit())
            .foregroundStyle(tint)
            .fixedSize()
    }
}
