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
                }
                .listRowBackground(Color.surface)
                Section {
                    WeeksChart(weeks: Array(response.weeks.suffix(8)), target: response.target)
                        .listRowInsets(.horizontal, Theme.Space.unit)
                }
                .listRowBackground(Color.clear)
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
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .title) private var ring = Theme.Size.ring

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.cardPad))
            : AnyLayout(HStackLayout(spacing: Theme.Space.cardPad))
        layout {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(KraftStats.weekLabel(current))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Color.kraftInk)
                Text("Kraft diese Woche")
                    .font(.title2.bold())
                    .foregroundStyle(Color.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                if let from = current.weekStart.noon(), let to = current.weekEnd.noon() {
                    Text((from..<to).formatted(.interval.day().month(.abbreviated)))
                        .font(.subheadline)
                        .foregroundStyle(Color.inkSecondary)
                }
                if current.metTarget {
                    Label("Ziel erreicht", systemImage: "checkmark")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.kraftInk)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            ringView
        }
        .padding(.vertical, Theme.Space.row)
    }

    private var ringView: some View {
        ZStack {
            Circle()
                .strokeBorder(Color.hairline, lineWidth: Theme.Size.ringTrack)
            Circle()
                .inset(by: Theme.Size.ringTrack / 2)
                .trim(from: 0, to: KraftStats.ringFraction(done: current.strengthSessions, target: target))
                .stroke(Color.kraft, style: StrokeStyle(lineWidth: Theme.Size.ringTrack, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(reduceMotion ? nil : Theme.Motion.ringFill, value: current.strengthSessions)
            Text("\(current.strengthSessions)/\(target)")
                .font(.system(.title, design: .rounded, weight: .bold).monospacedDigit())
                .foregroundStyle(Color.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .padding(Theme.Size.ringTrack * 1.5)
                .contentTransition(.numericText())
        }
        .frame(width: ring, height: ring)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Kraft diese Woche: \(current.strengthSessions) von \(target)")
    }
}

private struct WeekDaysRow: View {
    let days: [KraftStats.WeekDay]
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var badge: CGFloat = 34

    var body: some View {
        Group {
            if typeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    ForEach(days) { WeekDayListRow(day: $0) }
                }
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 0) {
                        ForEach(days) { day in
                            WeekDayColumn(day: day, badge: badge)
                                .frame(maxWidth: .infinity)
                        }
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: badge), spacing: 0)]) {
                        ForEach(days) { WeekDayColumn(day: $0, badge: badge) }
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
    let badge: CGFloat

    var body: some View {
        VStack(spacing: Theme.Space.unit) {
            ScaledLabel(text: day.short, style: .subheadline, colorName: "inkSecondary", alignment: .center)
            ScaledLabel(
                text: day.date.day.formatted(),
                style: .body,
                weight: .semibold,
                colorName: day.timing == .today ? "paper" : "ink",
                alignment: .center
            )
            .frame(width: badge, height: badge)
            .background(day.timing == .today ? Color.ink : Color.clear, in: Circle())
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
            if day.strength || day.planned { Dot(color: .kraft, filled: day.strength) }
            if day.bike { Dot(color: .rad) }
            if day.swim { Dot(color: .wasser) }
        }
        .frame(height: Theme.Size.pointMarker)
    }
}

private struct Dot: View {
    let color: Color
    var filled = true

    var body: some View {
        Circle()
            .fill(filled ? color : Color.clear)
            .overlay {
                if !filled { Circle().strokeBorder(color, lineWidth: Theme.Size.cardStroke * 1.5) }
            }
            .frame(width: Theme.Size.pointMarker, height: Theme.Size.pointMarker)
    }
}

private struct WeeksChart: View {
    let weeks: [WeekStat]
    let target: Int
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardPad) {
            ViewThatFits(in: .horizontal) {
                HStack {
                    title
                    Spacer()
                    goal
                }
                VStack(alignment: .leading) {
                    title
                    goal
                }
            }
            if typeSize.isAccessibilitySize {
                ForEach(weeks, id: \.weekStart) { week in
                    HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
                        Text(KraftStats.weekLabel(week))
                            .fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 0)
                        Text(week.strengthSessions, format: .number)
                            .bold()
                            .layoutPriority(1)
                    }
                    .monospacedDigit()
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(KraftStats.barAccessibilityLabel(week))
                }
            } else {
                chart
            }
        }
        .foregroundStyle(Color.ink)
    }

    private var title: some View {
        Text("Letzte 8 Wochen")
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
    }

    private var goal: some View {
        HStack(spacing: Theme.Space.row) {
            Path { path in
                path.move(to: .zero)
                path.addLine(to: CGPoint(x: Theme.Space.section, y: 0))
            }
            .stroke(style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
            .frame(width: Theme.Space.section, height: 1)
            .accessibilityHidden(true)
            Text("Ziel \(target)")
                .font(.subheadline)
                .monospacedDigit()
        }
        .foregroundStyle(Color.inkSecondary)
    }

    private var chart: some View {
        Chart {
            ForEach(weeks, id: \.weekStart) { week in
                BarMark(
                    x: .value("Kalenderwoche", KraftStats.isoWeekNumber(week.weekStart).formatted()),
                    y: .value("Krafttrainings", week.strengthSessions),
                    width: .ratio(0.58)
                )
                .foregroundStyle(week.weekStart == weeks.last?.weekStart ? Color.kraft : Color.inkSecondary)
                .cornerRadius(Theme.Radius.control / 2)
                .annotation(position: .top, spacing: Theme.Space.unit) {
                    Text(week.strengthSessions, format: .number)
                        .font(.system(.subheadline, design: .rounded, weight: .bold).monospacedDigit())
                        .foregroundStyle(Color.ink)
                }
                .accessibilityLabel(KraftStats.barAccessibilityLabel(week))
            }
            RuleMark(y: .value("Ziel", target))
                .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 3]))
                .foregroundStyle(Color.inkSecondary)
        }
        .chartYAxis(.hidden)
        .chartXAxis {
            AxisMarks(values: .automatic) { _ in
                AxisValueLabel()
                    .font(.footnote.monospacedDigit())
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .frame(height: Theme.Size.chartWeeks)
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
                .font(.title2.bold())
                .foregroundStyle(Color.ink)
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
            .defaultScrollAnchor(.trailing, for: .initialOffset)
            .defaultScrollAnchor(.leading, for: .alignment)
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
