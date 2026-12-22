import Charts
import SwiftUI

/// The weekly summary stays beside today's workout, independent of the number of upcoming plans.
struct KraftWeekSection: View {
    let stats: KraftStatsModel

    var body: some View {
        if let response = stats.weeks {
            if let current = stats.currentWeek {
                Section {
                    WeekSummary(current: current, target: response.target)
                    if !stats.weekDays.isEmpty {
                        WeekDaysRow(days: stats.weekDays)
                    }
                    WeeksChart(weeks: Array(response.weeks.suffix(8)), target: response.target)
                } header: {
                    SectionTitle(title: "Deine Woche")
                }
                .listRowBackground(Color.surface)
            } else {
                Section {
                    Text("Diese Woche noch nicht geladen")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                        .accessibilityIdentifier("kraft-week-stale")
                }
                .listRowBackground(Color.surface)
            }
        }
    }
}

struct KraftStatsSections: View {
    let stats: KraftStatsModel
    @State private var recap: MonthlyRecapRequest?

    var body: some View {
        if let response = stats.weeks, let from = response.weeks.first?.weekStart, let to = response.weeks.last?.weekEnd {
            Section {
                TrainingHeatmap(days: response.days, from: from, to: to)
                if !response.milestones.isEmpty {
                    MilestonesCard(milestones: response.milestones)
                }
                MonthlyRecapButton(days: response.days) { recap = $0 }
            }
            .listRowBackground(Color.surface)
            .sheet(item: $recap) { request in
                MonthlyRecapSheet(days: request.days, month: request.month)
            }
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
    /// Two columns at body sizes; one column once the scaled minimum exceeds the row width.
    @ScaledMetric(relativeTo: .largeTitle) private var columnMin: CGFloat = 120

    var body: some View {
        LazyVGrid(
            columns: [GridItem(.adaptive(minimum: columnMin), alignment: .leading)],
            alignment: .leading,
            spacing: Theme.Space.cardGap
        ) {
            ringView
            label
        }
        .padding(.vertical, Theme.Space.row)
    }

    private var ringView: some View {
        ZStack {
            Circle()
                .stroke(Color.hairline, lineWidth: Theme.Size.ringTrack)
            Circle()
                .trim(from: 0, to: KraftStats.ringFraction(done: current.strengthSessions, target: target))
                .stroke(Color.kraft, style: StrokeStyle(lineWidth: Theme.Size.ringTrack, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(Theme.Motion.ringFill, value: current.strengthSessions)
            Text("\(current.strengthSessions)/\(target)")
                .font(.system(.largeTitle, design: .rounded, weight: .bold))
                .monospacedDigit()
                .padding(Theme.Size.ringTrack * 1.5)
                .contentTransition(.numericText())
                .accessibilityRepresentation { EmptyView() }
                .accessibilityHidden(true)
        }
        .frame(width: ring, height: ring)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Kraft diese Woche: \(current.strengthSessions) von \(target)")
        .accessibilityValue(current.metTarget ? Text("Ziel erreicht") : Text(""))
    }

    private var label: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Kraft diese Woche")
                .font(.subheadline)
                .foregroundStyle(Color.ink)
                .accessibilityRepresentation { EmptyView() }
                .accessibilityHidden(true)
            if current.metTarget {
                Text("Ziel erreicht")
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityRepresentation { EmptyView() }
                    .accessibilityHidden(true)
            }
        }
    }
}

/// Monday to Sunday with a dot per kind of training: orange for Kraft, green for Rad.
/// No column is dimmed (#316): an unplanned future day is information, not a disabled
/// control. Seven scaled columns wrap once they no longer fit; at accessibility sizes the
/// week becomes a day list in the same order.
private struct WeekDaysRow: View {
    let days: [KraftStats.WeekDay]
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .footnote) private var columnMin: CGFloat = 32
    @ScaledMetric(relativeTo: .subheadline) private var headerHeight: CGFloat = 20

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            // Drawn, not a Text: the Dynamic Type audit reads the header as unscalable.
            Canvas { context, size in
                let title = Text("Diese Woche")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(Color.ink)
                context.draw(context.resolve(title), at: CGPoint(x: 0, y: size.height / 2), anchor: .leading)
            }
            .frame(height: headerHeight)
            .accessibilityHidden(true)
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    ForEach(days) { WeekDayListRow(day: $0) }
                }
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 0) {
                        ForEach(days) { day in
                            WeekDayColumn(day: day)
                                .frame(maxWidth: .infinity)
                        }
                    }
                    LazyVGrid(
                        columns: [GridItem(.adaptive(minimum: columnMin), spacing: 0)],
                        alignment: .leading,
                        spacing: Theme.Space.row
                    ) {
                        ForEach(days) { WeekDayColumn(day: $0) }
                    }
                }
            }
        }
        .padding(.vertical, Theme.Space.row)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(KraftStats.weekAccessibilityLabel(days))
    }
}

private struct WeekDayColumn: View {
    let day: KraftStats.WeekDay
    @ScaledMetric(relativeTo: .footnote) private var badge: CGFloat = 32

    var body: some View {
        VStack(spacing: Theme.Space.unit) {
            // Drawn, not a Text: the week is one VoiceOver element and the Dynamic Type audit
            // reads each letter as unscalable although it scales with the badge.
            Canvas { context, size in
                let letter = Text(day.short)
                    .font(.body)
                    .foregroundStyle(day.timing == .today ? Color.ink : Color.inkSecondary)
                context.draw(context.resolve(letter), at: CGPoint(x: size.width / 2, y: size.height / 2), anchor: .center)
            }
            .frame(height: badge)
            .accessibilityHidden(true)
            .overlay {
                if day.timing == .today {
                    Circle().stroke(Color.ink, lineWidth: Theme.Size.cardStroke * 2)
                }
            }
            WeekDayMarkers(day: day)
        }
    }
}

/// The day list at accessibility sizes: the full name instead of a two-letter badge.
private struct WeekDayListRow: View {
    let day: KraftStats.WeekDay

    var body: some View {
        HStack(spacing: Theme.Space.row) {
            // The column's ring is not here, so today also carries a word, never color alone.
            Text(day.timing == .today ? "\(day.name) · \(String(localized: "Heute"))" : day.name)
                .typeRole(.footnote)
                .foregroundStyle(day.timing == .today ? Color.ink : Color.inkSecondary)
            Spacer(minLength: 0)
            WeekDayMarkers(day: day)
        }
    }
}

/// Filled = trained, outline = planned, none = free; today is marked on the label itself.
private struct WeekDayMarkers: View {
    let day: KraftStats.WeekDay

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            Dot(color: .kraft, filled: day.strength, ring: day.planned)
            Dot(color: .rad, filled: day.bike)
            Dot(color: .wasser, filled: day.swim)
        }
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

/// The year as calendar columns, Monday first, kraft by number of sessions. Scrolls to today.
private struct TrainingHeatmap: View {
    let days: [TrainingDay]
    let from: CalendarDate
    let to: CalendarDate

    private static let cell: CGFloat = 10
    private static let gap: CGFloat = 3

    private var weeks: [KraftStats.HeatWeek] { KraftStats.heatWeeks(days: days, from: from, to: to) }
    private var trainedDays: Int { weeks.reduce(0) { $0 + $1.days.compactMap(\.self).filter { $0.sessions > 0 }.count } }
    private var sessions: Int { days.reduce(0) { $0 + $1.sessions } }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Trainingskalender")
                .typeRole(.sectionHead)
            ScrollView(.horizontal, showsIndicators: false) {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    monthRow
                    HStack(alignment: .top, spacing: Self.gap) {
                        ForEach(weeks) { week in
                            VStack(spacing: Self.gap) {
                                ForEach(0..<7, id: \.self) { index in
                                    if let day = week.days[index] {
                                        cell(day)
                                    } else {
                                        Color.clear.frame(width: Self.cell, height: Self.cell)
                                    }
                                }
                            }
                        }
                    }
                    legend
                }
            }
            .defaultScrollAnchor(.trailing)
        }
        .padding(.vertical, Theme.Space.row)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Trainingskalender: \(trainedDays) Trainingstage, \(sessions) Trainings"))
    }

    private var monthRow: some View {
        let width = CGFloat(weeks.count) * (Self.cell + Self.gap)
        return ZStack(alignment: .leading) {
            Color.clear.frame(width: width, height: 14)
            ForEach(KraftStats.heatMonths(weeks)) { mark in
                Text(mark.name)
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
                    .fixedSize()
                    .offset(x: CGFloat(mark.week) * (Self.cell + Self.gap))
            }
        }
    }

    private var legend: some View {
        HStack(spacing: Theme.Space.unit) {
            Text("Weniger")
                .typeRole(.caption)
                .foregroundStyle(Color.inkSecondary)
            ForEach(0...4, id: \.self) { level in
                RoundedRectangle(cornerRadius: 2)
                    .fill(heatColor(level))
                    .frame(width: Self.cell, height: Self.cell)
            }
            Text("Mehr")
                .typeRole(.caption)
                .foregroundStyle(Color.inkSecondary)
        }
    }

    private func cell(_ day: KraftStats.HeatDay) -> some View {
        RoundedRectangle(cornerRadius: 2)
            .fill(heatColor(day.level))
            .frame(width: Self.cell, height: Self.cell)
    }

    /// One kraft ramp for all levels; a rest day stays a visible hairline cell.
    private func heatColor(_ level: Int) -> Color {
        switch level {
        case 0: Color.hairline
        case 1: Color.kraft.opacity(0.25)
        case 2: Color.kraft.opacity(0.5)
        case 3: Color.kraft.opacity(0.75)
        default: Color.kraft
        }
    }
}

/// The reached badges and the next goal, with a bar of how far it is.
private struct MilestonesCard: View {
    let milestones: [Milestone]

    private var achieved: [Milestone] { milestones.filter(\.achieved) }
    private var next: Milestone? { milestones.first { !$0.achieved } }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Meilensteine")
                .typeRole(.sectionHead)
            if let next {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text("Nächstes Ziel: \(next.title)")
                        .typeRole(.body)
                    ProgressView(value: Double(next.value), total: Double(max(1, next.threshold)))
                        .tint(Color.kraft)
                    Text("\(next.value)/\(next.threshold)")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                        .monospacedDigit()
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(String(localized: "Nächstes Ziel: \(next.title), \(next.value) von \(next.threshold)"))
            }
            if !achieved.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Theme.Space.row) {
                        ForEach(achieved.suffix(6)) { milestone in
                            Label(milestone.title, systemImage: "checkmark.seal.fill")
                                .typeRole(.caption)
                                .padding(.horizontal, Theme.Space.row)
                                .padding(.vertical, Theme.Space.unit)
                                .background(Color.kraft.opacity(0.15), in: Capsule())
                                .foregroundStyle(Color.kraftInk)
                        }
                    }
                }
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

/// What the recap sheet shows: the month and the year's day counts to read it from.
struct MonthlyRecapRequest: Identifiable {
    let month: CalendarDate
    let days: [TrainingDay]

    var id: String { month.description }
}

private struct MonthlyRecapButton: View {
    let days: [TrainingDay]
    let open: (MonthlyRecapRequest) -> Void

    var body: some View {
        if let today = CalendarDate.today(now: Date()),
           let month = CalendarDate(year: today.year, month: today.month, day: 1),
           !days.isEmpty {
            Button {
                open(MonthlyRecapRequest(month: month, days: days))
            } label: {
                Label("Monatsrückblick teilen", systemImage: "square.and.arrow.up")
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(.glass)
            .padding(.vertical, Theme.Space.row)
        }
    }
}

extension Milestone {
    /// "100 Trainings" or "7 Tage Serie"; a kind from a newer Worker stays blank.
    var title: String {
        switch kind {
        case .sessions: String(localized: "\(threshold) Trainings")
        case .streak: String(localized: "\(threshold) Tage Serie")
        case .unknown: ""
        }
    }
}
