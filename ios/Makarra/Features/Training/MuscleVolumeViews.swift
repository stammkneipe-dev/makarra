import Charts
import SwiftUI

/// "Muskelgruppen": sets per muscle this week against the mean of the earlier weeks.
/// A failed first load leaves the card out, like the other stats sections.
struct MuscleVolumeSection: View {
    let model: MuscleVolumeModel

    var body: some View {
        switch model.content {
        case .loading:
            Section(String(localized: "Muskelgruppen")) {
                ForEach(MusclePlaceholder.rows) { row in
                    MuscleRowView(row: row, scaleMax: 12).loadingPlaceholder()
                }
            }
            .listRowBackground(Color.surface)
        case .loaded(let response):
            MuscleVolumeCard(response: response)
        case .failed:
            EmptyView()
        }
    }
}

private enum MusclePlaceholder {
    static let rows = [
        KraftStats.MuscleRow(muscle: .chest, current: 9, average: 8),
        KraftStats.MuscleRow(muscle: .back, current: 6, average: 7),
        KraftStats.MuscleRow(muscle: .quads, current: 4, average: 5),
    ]
}

private struct MuscleVolumeCard: View {
    let response: MuscleVolumeResponse

    var body: some View {
        let rows = KraftStats.muscleRows(response.summary)
        let scaleMax = max(rows.map { max($0.current, $0.average ?? 0) }.max() ?? 0, 1)
        Section(String(localized: "Muskelgruppen")) {
            if rows.isEmpty {
                Text(String(localized: "Noch keine Kraftsätze in den letzten 8 Wochen."))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
            ForEach(rows) { row in
                NavigationLink(value: MuscleDetailRoute(muscle: row.muscle)) {
                    MuscleRowView(row: row, scaleMax: scaleMax)
                }
            }
            if !rows.isEmpty, let without = KraftStats.musclesWithoutSets(response.summary) {
                Text(without)
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            }
            if let note = KraftStats.unassignedNote(response.weeks.last?.unassignedSets ?? 0) {
                Text(note)
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .listRowBackground(Color.surface)
    }
}

/// Label, a bar for this week with a short rule at the mean, and the numbers. From accessibility
/// sizes on the bar goes and the row is text only.
private struct MuscleRowView: View {
    let row: KraftStats.MuscleRow
    let scaleMax: Double
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(spacing: Theme.Space.cardGap))
        layout {
            Text(row.muscle.label)
                .typeRole(.body)
                .frame(minWidth: 96, alignment: .leading)
            if !dynamicTypeSize.isAccessibilitySize {
                MuscleBar(row: row, scaleMax: scaleMax)
            }
            Text(KraftStats.muscleValue(row))
                .typeRole(.subhead)
                .monospacedDigit()
                .foregroundStyle(Color.inkSecondary)
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(KraftStats.muscleAccessibilityLabel(row))
    }
}

private struct MuscleBar: View {
    let row: KraftStats.MuscleRow
    let scaleMax: Double

    var body: some View {
        Chart {
            BarMark(xStart: .value("Start", 0), xEnd: .value("Sätze", row.current), y: .value("Muskel", "w"))
                .foregroundStyle(Color.kraft)
                .cornerRadius(Theme.Radius.bar)
            if let average = row.average {
                RuleMark(x: .value("Schnitt", average), yStart: .value("oben", 0), yEnd: .value("unten", 1))
                    .lineStyle(StrokeStyle(lineWidth: 2))
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .chartXScale(domain: 0...scaleMax)
        .chartXAxis(.hidden)
        .chartYAxis(.hidden)
        .frame(height: Theme.Size.pointMarker * 2)
        .accessibilityHidden(true)
    }
}
