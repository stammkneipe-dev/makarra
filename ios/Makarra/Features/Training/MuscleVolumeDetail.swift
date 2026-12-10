import Charts
import SwiftUI

/// Eight weeks of one muscle with the neutral 10–20 reference band and the week's tonnage.
struct MuscleVolumeDetail: View {
    let model: MuscleVolumeModel
    @State private var muscle: Muscle

    init(model: MuscleVolumeModel, muscle: Muscle) {
        self.model = model
        _muscle = State(initialValue: muscle)
    }

    var body: some View {
        content
            .navigationTitle(String(localized: "Muskelgruppen"))
            .navigationBarTitleDisplayMode(.inline)
            .refreshable { await model.load() }
    }

    @ViewBuilder private var content: some View {
        switch model.content {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.paper)
        case .failed(let error):
            ContentUnavailableView {
                Label(String(localized: "Nicht geladen"), systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button(String(localized: "Erneut")) { Task { await model.load() } }
                    .buttonStyle(.glass)
            }
        case .loaded(let response):
            List {
                Section {
                    Picker(String(localized: "Muskelgruppe"), selection: $muscle) {
                        ForEach(Muscle.allCases, id: \.self) { muscle in
                            Text(muscle.label).tag(muscle)
                        }
                    }
                    .pickerStyle(.menu)
                    .tint(Color.kraftInk)
                    MuscleWeeksChart(points: KraftStats.muscleWeekPoints(response.weeks, muscle: muscle), muscle: muscle)
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
        }
    }
}

private struct MuscleWeeksChart: View {
    let points: [KraftStats.MuscleWeekPoint]
    let muscle: Muscle

    var body: some View {
        let band = KraftStats.muscleBand
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            Chart {
                RectangleMark(yStart: .value("von", band.lowerBound), yEnd: .value("bis", band.upperBound))
                    .foregroundStyle(Color.inkSecondary.opacity(0.12))
                ForEach(points) { point in
                    BarMark(x: .value("Kalenderwoche", point.label), y: .value("Sätze", point.sets))
                        .foregroundStyle(Color.kraft.opacity(point.id == points.last?.id ? 1 : 0.45))
                        .cornerRadius(Theme.Radius.bar)
                }
            }
            .chartYScale(domain: 0...max(band.upperBound + 2, points.map(\.sets).max() ?? 0))
            .frame(height: Theme.Size.chartProgress)
            .accessibilityChartDescriptor(MuscleChartDescriptor(points: points, muscle: muscle))

            Text(String(localized: "Orientierung aus Studien zum Muskelaufbau: oft 10–20 Sätze pro Woche und Muskel. Kein persönliches Ziel."))
                .typeRole(.caption)
                .foregroundStyle(Color.inkSecondary)

            if let current = points.last {
                let tonnage = current.tonnageKg.formatted(.number.precision(.fractionLength(0)))
                Text(String(localized: "Diese Woche: \(tonnage) kg bewegt, nur Sätze mit diesem Muskel als Hauptmuskel"))
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

private struct MuscleChartDescriptor: AXChartDescriptorRepresentable {
    let points: [KraftStats.MuscleWeekPoint]
    let muscle: Muscle

    func makeChartDescriptor() -> AXChartDescriptor {
        KraftStats.muscleChartDescriptor(points, muscle: muscle)
    }
}
