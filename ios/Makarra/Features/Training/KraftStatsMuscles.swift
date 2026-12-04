import Charts
import Foundation

/// Pure helpers for the "Muskelgruppen" card and its detail (ADR-011).
extension KraftStats {
    /// One card row: this week's sets and the mean of the earlier weeks.
    struct MuscleRow: Sendable, Equatable, Identifiable {
        let muscle: Muscle
        let current: Double
        let average: Double?

        var id: Muscle { muscle }
    }

    /// Lower and upper bound of the grey reference band in the detail.
    static let muscleBand: ClosedRange<Double> = 10...20

    /// "6", "1,5": at most one decimal.
    static func setCount(_ value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)).locale(locale))
    }

    /// Muscles with sets this week or on average, most sets this week first, ties in taxonomy order.
    static func muscleRows(_ summary: [MuscleSummary]) -> [MuscleRow] {
        let order = Dictionary(uniqueKeysWithValues: Muscle.allCases.enumerated().map { ($1, $0) })
        return summary
            .filter { $0.currentSets > 0 || ($0.averageSets ?? 0) > 0 }
            .sorted { left, right in
                left.currentSets != right.currentSets
                    ? left.currentSets > right.currentSets
                    : order[left.muscle, default: 0] < order[right.muscle, default: 0]
            }
            .map { MuscleRow(muscle: $0.muscle, current: $0.currentSets, average: $0.averageSets) }
    }

    /// The shared end of every bar's scale: the largest current or average value, at least 1.
    static func muscleScaleMax(_ rows: [MuscleRow]) -> Double {
        max(rows.map { max($0.current, $0.average ?? 0) }.max() ?? 0, 1)
    }

    /// Share of the bar width for a value on the shared scale, clamped to 0...1.
    static func barFraction(_ value: Double, scaleMax: Double) -> Double {
        guard scaleMax > 0 else { return 0 }
        return min(max(value / scaleMax, 0), 1)
    }

    /// "Ohne Sätze: Bizeps, Waden", or nil when every muscle has sets.
    static func musclesWithoutSets(_ summary: [MuscleSummary], locale: Locale = .current) -> String? {
        let names = summary
            .filter { $0.currentSets == 0 && ($0.averageSets ?? 0) == 0 }
            .map { muscleName($0.muscle, locale: locale) }
        guard !names.isEmpty else { return nil }
        let list = names.joined(separator: ", ")
        return String(localized: "Ohne Sätze: \(list)", locale: locale)
    }

    /// "2 Sätze ohne Muskelgruppe" for the current week, nil at 0.
    static func unassignedNote(_ count: Int, locale: Locale = .current) -> String? {
        switch count {
        case ...0: nil
        case 1: String(localized: "1 Satz ohne Muskelgruppe", locale: locale)
        default: String(localized: "\(count) Sätze ohne Muskelgruppe", locale: locale)
        }
    }

    /// "6 · Ø 9,5", or "6" without an average.
    static func muscleValue(_ row: MuscleRow, locale: Locale = .current) -> String {
        let current = setCount(row.current, locale: locale)
        guard let average = row.average else { return current }
        let mean = setCount(average, locale: locale)
        return String(localized: "\(current) · Ø \(mean)", locale: locale)
    }

    /// "Brust: 6 Sätze diese Woche, Schnitt 9,5".
    static func muscleAccessibilityLabel(_ row: MuscleRow, locale: Locale = .current) -> String {
        let name = muscleName(row.muscle, locale: locale)
        let current = setCount(row.current, locale: locale)
        let sets = row.current == 1
            ? String(localized: "\(name): 1 Satz diese Woche", locale: locale)
            : String(localized: "\(name): \(current) Sätze diese Woche", locale: locale)
        guard let average = row.average else { return sets }
        let mean = setCount(average, locale: locale)
        return String(localized: "\(sets), Schnitt \(mean)", locale: locale)
    }

    static func muscleName(_ muscle: Muscle, locale: Locale = .current) -> String {
        var resource = muscle.label
        resource.locale = locale
        return String(localized: resource)
    }

    static func weekLabel(_ week: MuscleWeek) -> String {
        String(localized: "KW \(isoWeekNumber(week.weekStart))")
    }

    /// One bar per week of the detail chart, oldest first.
    struct MuscleWeekPoint: Sendable, Equatable, Identifiable {
        let label: String
        let sets: Double
        let tonnageKg: Double

        var id: String { label }
    }

    static func muscleWeekPoints(_ weeks: [MuscleWeek], muscle: Muscle) -> [MuscleWeekPoint] {
        weeks.map { week in
            MuscleWeekPoint(
                label: weekLabel(week),
                sets: week.sets(muscle),
                tonnageKg: week.muscles.first { $0.muscle == muscle }?.tonnageKg ?? 0)
        }
    }

    /// "Höchster Wert KW 49 mit 12 Sätzen", nil without sets.
    static func muscleChartSummary(_ points: [MuscleWeekPoint], locale: Locale = .current) -> String? {
        guard let top = points.max(by: { $0.sets < $1.sets }), top.sets > 0 else { return nil }
        let sets = setCount(top.sets, locale: locale)
        return String(localized: "Höchster Wert \(top.label) mit \(sets) Sätzen", locale: locale)
    }

    /// Audio Graph: x is the calendar week, y the sets, one series for the chosen muscle.
    static func muscleChartDescriptor(_ points: [MuscleWeekPoint], muscle: Muscle, locale: Locale = .current) -> AXChartDescriptor {
        let top = points.map(\.sets).max() ?? 0
        let xAxis = AXCategoricalDataAxisDescriptor(
            title: String(localized: "Kalenderwoche", locale: locale),
            categoryOrder: points.map(\.label))
        let yAxis = AXNumericDataAxisDescriptor(
            title: String(localized: "Sätze", locale: locale),
            range: 0...max(top, 1),
            gridlinePositions: []
        ) { setCount($0, locale: locale) }
        let series = AXDataSeriesDescriptor(
            name: muscleName(muscle, locale: locale),
            isContinuous: false,
            dataPoints: points.map { AXDataPoint(x: $0.label, y: $0.sets) })
        return AXChartDescriptor(
            title: muscleName(muscle, locale: locale),
            summary: muscleChartSummary(points, locale: locale),
            xAxis: xAxis,
            yAxis: yAxis,
            additionalAxes: [],
            series: [series])
    }
}
