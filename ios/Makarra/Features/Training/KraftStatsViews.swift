import Charts
import SwiftUI

/// The week ring, this week's days, the last eight weeks, and the progression list above the plans.
struct KraftStatsSections: View {
    let stats: KraftStatsModel

    var body: some View {
        if let response = stats.weeks, let current = response.weeks.last {
            Section {
                WeekSummary(current: current, target: response.target)
                if !stats.weekDays.isEmpty {
                    WeekDaysRow(days: stats.weekDays)
                }
                WeeksChart(weeks: response.weeks, target: response.target)
            }
            .listRowBackground(Color.surface)
        }
        MuscleVolumeSection(model: stats.muscles)
        if !stats.progress.isEmpty {
            ProgressionSection(rows: stats.progress)
        }
        CalculatorSection(best: stats.progress.max { ($0.lastE1rmKg ?? 0) < ($1.lastE1rmKg ?? 0) })
    }
}

private struct WeekSummary: View {
    let current: WeekStat
    let target: Int
    /// Grows with the `display` digits inside it, which scale relative to `.largeTitle`.
    @ScaledMetric(relativeTo: .largeTitle) private var ring = Theme.Size.ring
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.cardGap))
            : AnyLayout(HStackLayout(spacing: Theme.Space.section))
        layout {
            ZStack {
                Circle()
                    .stroke(Color.hairline, lineWidth: Theme.Size.ringTrack)
                Circle()
                    .trim(from: 0, to: KraftStats.ringFraction(done: current.strengthSessions, target: target))
                    .stroke(Color.kraft, style: StrokeStyle(lineWidth: Theme.Size.ringTrack, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .animation(Theme.Motion.ringFill, value: current.strengthSessions)
                Text("\(current.strengthSessions)/\(target)")
                    .typeRole(.display)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .padding(Theme.Size.ringTrack * 1.5)
                    .contentTransition(.numericText())
            }
            .frame(width: ring, height: ring)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Kraft diese Woche: \(current.strengthSessions) von \(target)")

            VStack(alignment: .leading, spacing: Theme.Space.row) {
                Text("Kraft diese Woche")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                if current.metTarget {
                    Text("Ziel erreicht")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.kraftInk)
                }
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

/// Monday to Sunday with a dot per kind of training: orange for Kraft, green for Rad.
private struct WeekDaysRow: View {
    let days: [KraftStats.WeekDay]

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Diese Woche")
                .typeRole(.sectionHead)
            HStack(spacing: 0) {
                ForEach(days) { day in
                    WeekDayColumn(day: day)
                        .frame(maxWidth: .infinity)
                }
            }
            // Seven columns stop fitting the width beyond this size. VoiceOver reads the whole week
            // from the label below, so the capped badges lose nothing.
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        }
        .padding(.vertical, Theme.Space.row)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(KraftStats.weekAccessibilityLabel(days))
    }
}

private struct WeekDayColumn: View {
    let day: KraftStats.WeekDay
    @ScaledMetric(relativeTo: .caption) private var badge: CGFloat = 32

    var body: some View {
        VStack(spacing: Theme.Space.unit) {
            Text(day.short)
                .typeRole(.footnote)
                .foregroundStyle(day.timing == .today ? Color.ink : Color.inkSecondary)
                .frame(width: badge, height: badge)
                .overlay {
                    if day.timing == .today {
                        Circle().stroke(Color.ink, lineWidth: Theme.Size.cardStroke * 2)
                    }
                }
            HStack(spacing: Theme.Space.unit) {
                Dot(color: .kraft, filled: day.strength, ring: day.planned)
                Dot(color: .rad, filled: day.bike)
            }
        }
        .opacity(day.timing == .future && !day.planned ? 0.4 : 1)
    }
}

/// A filled dot for a training, or an empty slot of the same size so columns line up.
private struct Dot: View {
    let color: Color
    let filled: Bool
    /// A planned day: the outline in the same color, never only a shade.
    var ring = false

    var body: some View {
        Circle()
            .fill(filled ? color : Color.clear)
            .overlay { if ring && !filled { Circle().strokeBorder(color, lineWidth: Theme.Size.cardStroke * 1.5) } }
            .frame(width: Theme.Size.pointMarker, height: Theme.Size.pointMarker)
    }
}

private struct WeeksChart: View {
    let weeks: [WeekStat]
    let target: Int

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Letzte 8 Wochen")
                .typeRole(.sectionHead)
            Chart {
                ForEach(weeks, id: \.weekStart) { week in
                    BarMark(
                        x: .value("Kalenderwoche", KraftStats.weekLabel(week)),
                        y: .value("Krafttrainings", week.strengthSessions)
                    )
                    .foregroundStyle(Color.kraft.opacity(week.weekStart == weeks.last?.weekStart ? 1 : 0.45))
                    .cornerRadius(Theme.Radius.bar)
                    .accessibilityLabel(KraftStats.barAccessibilityLabel(week))
                }
                RuleMark(y: .value("Ziel", target))
                    .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 3]))
                    .foregroundStyle(Color.inkSecondary)
                    .annotation(position: .top, alignment: .leading) {
                        Text("Ziel \(target)")
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkSecondary)
                    }
            }
            .chartYAxis(.hidden)
            .frame(height: Theme.Size.chartWeeks)
        }
        .padding(.vertical, Theme.Space.row)
    }
}
