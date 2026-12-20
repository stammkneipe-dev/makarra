import SwiftUI

/// The Plan tab's day list while the first load of a week runs: one unit card and a second shorter
/// one, in the same row shape as `PlanCard`.
struct PlanDaySkeleton: View {
    var body: some View {
        SkeletonPulse {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                ForEach(0..<2, id: \.self) { index in
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        HStack {
                            SkeletonBar(width: index == 0 ? 170 : 130, height: 20)
                            Spacer(minLength: Theme.Space.row)
                            SkeletonCircle(size: 24)
                        }
                        SkeletonBar(width: 140, height: 12)
                        ForEach(0..<2, id: \.self) { _ in
                            HStack {
                                SkeletonBar(width: 120, height: 14)
                                Spacer(minLength: Theme.Space.row)
                                SkeletonBar(width: 70, height: 14)
                            }
                        }
                    }
                    .padding(.vertical, Theme.Space.row)
                }
            }
        }
        .skeletonAccessibility()
    }
}

/// The head of the Plan tab before the run and the routines answered: the title stays, its lines
/// and their action are placeholders.
struct PlanHeadSkeleton: View {
    var body: some View {
        SkeletonPulse {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                SkeletonBar(width: 190, height: 16)
                SkeletonBar(width: 240, height: 12)
                SkeletonBar(height: 6)
            }
        }
        .accessibilityHidden(true)
    }
}
