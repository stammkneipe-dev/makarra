import SwiftUI

/// The Heute tab while its first load runs: the plan card, the spontaneous start and the week row,
/// in the same sections as the real content.
struct TodaySkeleton: View {
    var body: some View {
        List {
            Section {
                SkeletonPulse { planCard }
                    .padding(.vertical, Theme.Space.row)
            }
            .listRowBackground(Color.surface)
            Section("Spontan trainieren") {
                SkeletonPulse {
                    VStack(alignment: .leading, spacing: Theme.Space.cardPad) {
                        ForEach(0..<2) { _ in
                            HStack(spacing: Theme.Space.cardPad) {
                                SkeletonCircle()
                                VStack(alignment: .leading, spacing: Theme.Space.row) {
                                    SkeletonBar(width: 150, height: 18)
                                    SkeletonBar(width: 190)
                                }
                            }
                        }
                    }
                }
                .padding(.vertical, Theme.Space.unit)
            }
            .listRowBackground(Color.surface)
            Section("Deine Woche") {
                SkeletonPulse {
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        SkeletonBar(width: 170, height: 20)
                        HStack(spacing: Theme.Space.unit) {
                            ForEach(0..<7) { _ in SkeletonCircle(size: 24) }
                        }
                        SkeletonBar(height: 60)
                    }
                }
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .contentMargins(.top, Theme.Space.cardGap, for: .scrollContent)
        .listSectionSpacing(Theme.Space.cardPad)
        // A List is its own accessibility container, so the rows stay silent and one overlay
        // speaks "Wird geladen" once.
        .accessibilityHidden(true)
        .overlay {
            Color.clear
                .accessibilityElement()
                .accessibilityLabel(Text("Wird geladen"))
                .accessibilityIdentifier("loading-skeleton")
                .allowsHitTesting(false)
        }
    }

    private var planCard: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    SkeletonBar(width: 120)
                    SkeletonBar(width: 200, height: 32)
                }
                Spacer(minLength: Theme.Space.row)
                SkeletonCircle(size: Theme.Size.planMark)
            }
            ForEach(0..<2) { _ in
                HStack {
                    SkeletonBar(width: 130, height: 14)
                    Spacer(minLength: Theme.Space.row)
                    SkeletonBar(width: 80, height: 14)
                }
                .frame(minHeight: 44)
            }
            SkeletonBar(height: 56)
        }
    }
}
