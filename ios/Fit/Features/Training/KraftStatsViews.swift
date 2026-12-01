import Charts
import SwiftUI

/// The week ring, the last eight weeks, and the progression card above the plans.
struct KraftStatsSections: View {
    let stats: KraftStatsModel

    var body: some View {
        if let response = stats.weeks, let current = response.weeks.last {
            Section {
                WeekSummary(current: current, target: response.target)
                WeeksChart(weeks: response.weeks, target: response.target)
            }
            .listRowBackground(Color.surface)
        }
        if !stats.trained.isEmpty {
            Section("Progression") {
                ProgressionCard(stats: stats)
            }
            .listRowBackground(Color.surface)
        }
    }
}

private struct WeekSummary: View {
    let current: WeekStat
    let target: Int

    var body: some View {
        HStack(spacing: Theme.Space.section) {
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
                    .contentTransition(.numericText())
            }
            .frame(width: Theme.Size.ring, height: Theme.Size.ring)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Kraft diese Woche: \(current.strengthSessions) von \(target)")

            VStack(alignment: .leading, spacing: Theme.Space.row) {
                Text("Kraft diese Woche")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                if current.metTarget {
                    Text("Ziel erreicht")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.kraft)
                }
                Label("\(current.bikeSessions)", systemImage: "bicycle")
                    .typeRole(.metric)
                    .foregroundStyle(Color.rad)
                    .accessibilityLabel("\(current.bikeSessions) Fahrten diese Woche")
            }
        }
        .padding(.vertical, Theme.Space.row)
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
                ForEach(Array(weeks.enumerated()), id: \.offset) { index, week in
                    BarMark(
                        x: .value("Woche", KraftStats.weekLabel(week)),
                        y: .value("Krafttrainings", week.strengthSessions)
                    )
                    .foregroundStyle(Color.kraft.opacity(index == weeks.count - 1 ? 1 : 0.45))
                    .cornerRadius(Theme.Radius.bar)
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

private struct ProgressionCard: View {
    let stats: KraftStatsModel

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            Picker("Übung", selection: selection) {
                ForEach(stats.trained) { exercise in
                    Text(exercise.name).tag(exercise.id)
                }
            }
            .pickerStyle(.menu)
            .tint(Color.ink)

            if !stats.points.isEmpty {
                Chart(stats.points) { point in
                    LineMark(x: .value("Datum", point.label), y: .value("kg", point.weightKg))
                        .foregroundStyle(Color.kraft)
                    PointMark(x: .value("Datum", point.label), y: .value("kg", point.weightKg))
                        .foregroundStyle(Color.kraft)
                        .annotation(position: .top) {
                            Text("\(point.reps)")
                                .typeRole(.footnote)
                                .foregroundStyle(Color.inkSecondary)
                        }
                }
                .chartXAxis(.hidden)
                .frame(height: Theme.Size.chartProgress)
            }

            if let suggestion = stats.suggestion {
                let row = KraftStats.suggestion(suggestion)
                Label(row.text, systemImage: row.symbol)
                    .typeRole(.callout)
                    .padding(Theme.Space.cardPad)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.kraftSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.control))
            }

            if let set = stats.best?.bestWeight {
                HStack(alignment: .firstTextBaseline) {
                    Text("Bestleistung")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                    Spacer()
                    Text("\(set.weightKg.formatted()) kg × \(set.reps)")
                        .typeRole(.metric)
                    Text(set.performedOn.description)
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
            }
        }
        .padding(.vertical, Theme.Space.row)
    }

    private var selection: Binding<String> {
        Binding(
            get: { stats.selectedID ?? "" },
            set: { id in Task { await stats.select(id) } }
        )
    }
}
