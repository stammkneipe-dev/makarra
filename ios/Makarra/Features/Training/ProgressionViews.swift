import Charts
import SwiftUI

/// One row per exercise trained in the last eight weeks, newest first; each opens its detail.
struct ProgressionSection: View {
    let rows: [ExerciseProgress]
    @State private var showAll = false

    var body: some View {
        Section("Progression") {
            ForEach(KraftStats.visibleProgress(rows, showAll: showAll)) { row in
                NavigationLink(value: row) {
                    ProgressionRow(progress: row)
                }
            }
            if rows.count > KraftStats.progressRowsShown {
                Button(showAll ? "Weniger anzeigen" : "Alle anzeigen (\(rows.count))") {
                    withAnimation(Theme.Motion.standard) { showAll.toggle() }
                }
                .tint(Color.kraftInk)
            }
        }
        .listRowBackground(Color.surface)
    }
}

private struct ProgressionRow: View {
    let progress: ExerciseProgress

    var body: some View {
        let trend = KraftStats.trend(progress)
        let next = KraftStats.suggestion(progress.suggestion)
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(progress.displayName)
                    .typeRole(.body)
                Text(KraftStats.lastLift(progress))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .monospacedDigit()
                Label(next.text, systemImage: next.symbol)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.kraftInk)
                if let e1rm = KraftStats.lastE1rm(progress) {
                    Text(e1rm)
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                        .monospacedDigit()
                }
            }
            Spacer(minLength: Theme.Space.row)
            Image(systemName: trend.symbol)
                .foregroundStyle(trend == .down ? Color.inkTertiary : Color.kraft)
                .accessibilityLabel("Trend \(trend.label)")
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .combine)
    }
}

/// The chart, next step, and best set of one exercise, pushed from the progression list.
struct ExerciseProgressDetail: View {
    let progress: ExerciseProgress
    @State private var model: ExerciseProgressModel

    init(app: LoginState, progress: ExerciseProgress) {
        self.progress = progress
        _model = State(initialValue: ExerciseProgressModel(app: app, exerciseID: progress.exerciseID))
    }

    var body: some View {
        List {
            Section {
                ProgressionCard(model: model, suggestion: progress.suggestion)
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle(progress.displayName)
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.load() }
        .refreshable { await model.load() }
    }
}

private struct ProgressionCard: View {
    let model: ExerciseProgressModel
    let suggestion: Progression
    @State private var metric = KraftStats.ProgressMetric.heaviest

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
            if !model.points.isEmpty {
                Picker(String(localized: "Verlauf"), selection: $metric) {
                    ForEach(KraftStats.ProgressMetric.allCases) { Text($0.label).tag($0) }
                }
                .pickerStyle(.segmented)
                ProgressChart(points: model.points, metric: metric)
            } else if !model.loaded {
                ProgressView()
                    .frame(maxWidth: .infinity, minHeight: Theme.Size.chartProgress)
            }

            let row = KraftStats.suggestion(suggestion)
            Label(row.text, systemImage: row.symbol)
                .typeRole(.callout)
                .padding(Theme.Space.cardPad)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.kraftSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.control))

            if let held = model.best?.bestDuration, let seconds = held.durationS {
                HStack(alignment: .firstTextBaseline) {
                    Text("Längste Zeit")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                    Spacer()
                    Text(HoldFormat.hold(seconds: seconds, weightKg: held.weightKg))
                        .typeRole(.metric)
                    Text(held.performedOn.name())
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
                .accessibilityElement(children: .combine)
            } else if let set = model.best?.bestWeight {
                HStack(alignment: .firstTextBaseline) {
                    Text("Bestleistung")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                    Spacer()
                    Text("\(set.weightKg.formatted()) kg × \(set.reps)")
                        .typeRole(.metric)
                    Text(set.performedOn.name())
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
                .accessibilityElement(children: .combine)
            }

            if let estimate = model.best?.bestEpley {
                OneRepMaxRow(estimate: estimate)
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

private struct ProgressChart: View {
    let points: [KraftStats.ProgressPoint]
    let metric: KraftStats.ProgressMetric

    var body: some View {
        Chart(points) { point in
            if let value = KraftStats.value(point, metric: metric) {
                LineMark(x: .value("Datum", point.label), y: .value("kg", value))
                    .foregroundStyle(Color.kraft)
                PointMark(x: .value("Datum", point.label), y: .value("kg", value))
                    .foregroundStyle(Color.kraft)
                    .annotation(position: .top) {
                        if metric == .heaviest {
                            Text("\(point.reps)")
                                .typeRole(.footnote)
                                .foregroundStyle(Color.inkSecondary)
                        }
                    }
            }
        }
        .chartXAxis(.hidden)
        .frame(height: Theme.Size.chartProgress)
    }
}

/// "Geschätztes 1RM  84 kg  aus 70 kg × 6" from the best Epley set.
private struct OneRepMaxRow: View {
    let estimate: EpleySnapshot

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(String(localized: "Geschätztes 1RM"))
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
            Spacer()
            Text(KraftStats.e1rmText(estimate.epley1RM))
                .typeRole(.metric)
            Text(KraftStats.e1rmSource(weightKg: estimate.set.weightKg, reps: estimate.set.reps))
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }
}
