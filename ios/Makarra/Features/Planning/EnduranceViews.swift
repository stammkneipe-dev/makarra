import SwiftUI

/// A read-only endurance unit in Plan and Heute: discipline, title, blocks with steps and totals.
/// Starting and executing stay out until a later contract; strength plans are unaffected.
struct EndurancePlanCard: View {
    let plan: EndurancePlan
    /// Known FTP in watts, if the deployment or profile has one. Without it only the percentage shows.
    var ftpW: Int?
    var showsDate = false

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack(spacing: Theme.Space.unit) {
                Label(plan.discipline.label, systemImage: plan.discipline.symbol)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                Spacer()
                if showsDate {
                    Text(plan.plannedOn.name())
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
            Text(plan.title)
                .typeRole(.sectionHead)
            ForEach(Array(plan.recipe.blocks.enumerated()), id: \.offset) { pair in
                block(pair.element)
            }
            if let summary = plan.summary {
                Text(summary.line)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .monospacedDigit()
            }
            if let notes = plan.notes, !notes.isEmpty {
                Text(notes)
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private func block(_ block: EnduranceBlock) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if block.repeatCount > 1 {
                Text("\(block.repeatCount) ×")
                    .typeRole(.caption)
                    .monospacedDigit()
                    .foregroundStyle(Color.inkSecondary)
            }
            ForEach(Array(block.steps.enumerated()), id: \.offset) { pair in
                step(pair.element)
            }
        }
    }

    private func step(_ step: EnduranceStep) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit) {
            Text(step.roleLabel)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
            Spacer(minLength: 0)
            Text(EnduranceFormat.step(step, ftpW: ftpW))
                .typeRole(.body)
                .monospacedDigit()
        }
    }
}
