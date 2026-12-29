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
                .font(.title2.bold())
                .foregroundStyle(Color.ink)
                .fixedSize(horizontal: false, vertical: true)
            ForEach(Array(plan.recipe.blocks.enumerated()), id: \.offset) { pair in
                block(pair.element)
            }
            if let summary = plan.summary {
                Divider()
                totals(summary)
            }
            if let notes = plan.notes, !notes.isEmpty {
                Text(notes)
                    .font(.subheadline)
                    .foregroundStyle(Color.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, Theme.Space.row)
        .accessibilityElement(children: .combine)
    }

    private func totals(_ summary: EnduranceSummary) -> some View {
        let splits = summary.splitLabels
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Theme.Space.row))
        return VStack(alignment: .leading, spacing: Theme.Space.unit) {
            layout {
                Text(summary.durationLabel)
                if let distance = summary.distanceLabel {
                    if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: 0) }
                    Text(distance)
                }
            }
            .font(.system(.body, design: .rounded, weight: .semibold))
            .foregroundStyle(Color.ink)
            if !splits.isEmpty {
                Text(splits.joined(separator: dynamicTypeSize.isAccessibilitySize ? "\n" : " · "))
                    .font(.subheadline)
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .monospacedDigit()
        .fixedSize(horizontal: false, vertical: true)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(summary.line)
    }

    private var discipline: some View {
        Label(plan.discipline.label, systemImage: plan.discipline.symbol)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(plan.discipline == .swim ? Color.wasser : Color.radInk)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var date: some View {
        Text(plan.plannedOn.name())
            .font(.footnote.weight(.medium))
            .foregroundStyle(Color.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func block(_ block: EnduranceBlock) -> some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.row))
            : AnyLayout(HStackLayout(spacing: Theme.Space.cardGap))
        return layout {
            if block.repeatCount > 1 {
                Text("\(block.repeatCount) ×")
                    .font(.system(.headline, design: .rounded).monospacedDigit())
                    .foregroundStyle(Color.ink)
                    .fixedSize()
                if !dynamicTypeSize.isAccessibilitySize {
                    Divider()
                }
            }
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                ForEach(Array(block.steps.enumerated()), id: \.offset) { pair in
                    step(pair.element)
                }
            }
        }
        .padding(.vertical, Theme.Space.unit)
    }

    @ViewBuilder
    private func step(_ step: EnduranceStep) -> some View {
        let role = Text(step.roleLabel)
            .font(.subheadline)
            .foregroundStyle(Color.inkSecondary)
        let value = Text(EnduranceFormat.step(step, ftpW: ftpW))
            .font(.system(.body, design: .rounded, weight: .semibold))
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
