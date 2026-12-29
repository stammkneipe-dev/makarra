import SwiftUI

/// The Fortschritt overview while its first load runs: the week summary with the ring, the heatmap
/// and the progression list, in the same sections as the real content.
struct ProgressSkeleton: View {
    var body: some View {
        SkeletonPulse {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                ForEach(0..<3, id: \.self) { index in
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        switch index {
                        case 0:
                            HStack(spacing: Theme.Space.cardPad) {
                                VStack(alignment: .leading, spacing: Theme.Space.row) {
                                    SkeletonBar(width: 140, height: 20)
                                    SkeletonBar(width: 90, height: 12)
                                    SkeletonBar(width: 110, height: 12)
                                }
                                Spacer(minLength: 0)
                                SkeletonCircle(size: Theme.Size.ring)
                            }
                        case 1:
                            SkeletonBar(width: 160, height: 20)
                            SkeletonBar(height: 120)
                        default:
                            SkeletonBar(width: 180, height: 20)
                            ForEach(0..<3, id: \.self) { _ in
                                HStack {
                                    SkeletonBar(width: 130, height: 14)
                                    Spacer(minLength: Theme.Space.row)
                                    SkeletonBar(width: 60, height: 14)
                                }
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
