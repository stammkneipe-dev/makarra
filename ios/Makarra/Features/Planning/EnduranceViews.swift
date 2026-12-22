import SwiftUI

/// A read-only endurance unit in Plan and Heute: discipline, title, blocks with steps and totals.
/// Starting and executing stay out until a later contract; strength plans are unaffected.
struct EndurancePlanCard: View {
    let plan: EndurancePlan
    /// Known FTP in watts, if the deployment or profile has one. Without it only the percentage shows.
    var ftpW: Int?
    var showsDate = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    discipline
                    if showsDate { date }
                }
            } else {
                HStack(spacing: Theme.Space.unit) {
                    discipline
                    Spacer()
                    if showsDate { date }
                }
            }
            Text(plan.title)
                .font(.title3.weight(.semibold))
                .fixedSize(horizontal: false, vertical: true)
            ForEach(Array(plan.recipe.blocks.enumerated()), id: \.offset) { pair in
                block(pair.element)
            }
            if let summary = plan.summary {
                Text(summary.line)
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(Color.ink)
                    .monospacedDigit()
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let notes = plan.notes, !notes.isEmpty {
                Text(notes)
                    .font(.caption)
                    .foregroundStyle(Color.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .combine)
    }

    private var discipline: some View {
        Label(plan.discipline.label, systemImage: plan.discipline.symbol)
            .font(.footnote.weight(.medium))
            .foregroundStyle(Color.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var date: some View {
        Text(plan.plannedOn.name())
            .font(.footnote.weight(.medium))
            .foregroundStyle(Color.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder
    private func block(_ block: EnduranceBlock) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if block.repeatCount > 1 {
                Text("\(block.repeatCount) ×")
                    .font(.caption)
                    .monospacedDigit()
                    .foregroundStyle(Color.inkSecondary)
            }
            ForEach(Array(block.steps.enumerated()), id: \.offset) { pair in
                step(pair.element)
            }
        }
    }

    @ViewBuilder
    private func step(_ step: EnduranceStep) -> some View {
        let role = Text(step.roleLabel)
            .font(.caption)
            .foregroundStyle(Color.inkTertiary)
        let value = Text(EnduranceFormat.step(step, ftpW: ftpW))
            .font(.body)
            .monospacedDigit()
            .fixedSize(horizontal: false, vertical: true)
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 2) {
                role
                value
            }
        } else {
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit) {
                role
                Spacer(minLength: 0)
                value.multilineTextAlignment(.trailing)
            }
        }
    }
}
