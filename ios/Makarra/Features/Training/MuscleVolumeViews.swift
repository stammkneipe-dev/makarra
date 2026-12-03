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
        let scaleMax = KraftStats.muscleScaleMax(rows)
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

/// Label, a bar for this week with a short rule at the mean, and the numbers. Label and value
/// columns have fixed widths, so every bar shares one scale. From accessibility sizes on the bar
/// goes and the row is text only.
private struct MuscleRowView: View {
    let row: KraftStats.MuscleRow
    let scaleMax: Double
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .body) private var labelWidth: CGFloat = 96
    @ScaledMetric(relativeTo: .subheadline) private var valueWidth: CGFloat = 92

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(spacing: Theme.Space.cardGap))
        layout {
            Text(row.muscle.label)
                .typeRole(.body)
                .frame(width: dynamicTypeSize.isAccessibilitySize ? nil : labelWidth, alignment: .leading)
            if !dynamicTypeSize.isAccessibilitySize {
                MuscleBar(row: row, scaleMax: scaleMax)
            }
            Text(KraftStats.muscleValue(row))
                .typeRole(.subhead)
                .monospacedDigit()
                .foregroundStyle(Color.inkSecondary)
                .lineLimit(1)
                .frame(width: dynamicTypeSize.isAccessibilitySize ? nil : valueWidth, alignment: .trailing)
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(KraftStats.muscleAccessibilityLabel(row))
    }
}

/// This week's sets as a bar and the mean as a short rule, both on the card's shared scale.
/// Plain shapes, so the length depends on nothing but `current / scaleMax`.
private struct MuscleBar: View {
    let row: KraftStats.MuscleRow
    let scaleMax: Double

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: Theme.Radius.bar)
                    .fill(Color.kraft)
                    .frame(width: width * KraftStats.barFraction(row.current, scaleMax: scaleMax), height: proxy.size.height * 0.6)
                if let average = row.average {
                    Rectangle()
                        .fill(Color.inkSecondary)
                        .frame(width: 2, height: proxy.size.height)
                        .offset(x: min(max(width * KraftStats.barFraction(average, scaleMax: scaleMax) - 1, 0), width - 2))
                }
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: Theme.Size.pointMarker * 2)
        .accessibilityHidden(true)
    }
}
