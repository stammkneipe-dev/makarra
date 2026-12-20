import Observation
import SwiftUI

/// One gray block of a loading skeleton. It is never a control and never speaks on its own; the
/// skeleton container is the one VoiceOver element.
struct SkeletonBar: View {
    var width: CGFloat?
    var height: CGFloat = 14

    var body: some View {
        RoundedRectangle(cornerRadius: height / 3)
            .fill(Color.inkTertiary.opacity(0.22))
            .frame(maxWidth: width ?? .infinity, alignment: .leading)
            .frame(height: height)
    }
}

struct SkeletonCircle: View {
    var size: CGFloat = 44

    var body: some View {
        Circle()
            .fill(Color.inkTertiary.opacity(0.22))
            .frame(width: size, height: size)
    }
}

/// The subtle pulse of a skeleton. With Reduce Motion it stays still at full opacity.
struct SkeletonPulse<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dimmed = false

    var body: some View {
        content()
            .opacity(dimmed ? 0.55 : 1)
            .animation(
                reduceMotion ? nil : .easeInOut(duration: 1.1).repeatForever(autoreverses: true),
                value: dimmed)
            .onAppear { dimmed = !reduceMotion }
    }
}

/// The 250 ms rule of a skeleton: a load that answers sooner never flashes one. It is a small
/// model instead of view state, so the wait and its cancellation can be tested.
@MainActor
@Observable
final class SkeletonDelay {
    static let threshold = Duration.milliseconds(250)

    private(set) var shown = false

    /// Waits the threshold while `isLoading`. A finished load or a cancelled task leaves it hidden.
    func wait(isLoading: Bool, sleep: @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }) async {
        guard isLoading else {
            shown = false
            return
        }
        do {
            try await sleep(Self.threshold)
        } catch {
            return
        }
        guard !Task.isCancelled else { return }
        shown = true
    }
}

extension View {
    /// One noninteractive VoiceOver element for a whole skeleton, read once as "Wird geladen".
    func skeletonAccessibility() -> some View {
        accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("Wird geladen"))
            .accessibilityIdentifier("loading-skeleton")
            .allowsHitTesting(false)
    }
}
