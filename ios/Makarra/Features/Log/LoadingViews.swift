import SwiftUI

/// Sample content for the first load. Only its shape matters: it is drawn redacted, so the
/// numbers never show, and the layout does not jump when the real rows replace it.
enum PlaceholderData {
    static let rowCount = 5

    static var rides: [BikeWorkout] {
        days.enumerated().map { index, day in
            BikeWorkout(
                id: "placeholder-ride-\(index)",
                clientRequestID: nil,
                performedOn: day,
                notes: nil,
                durationMin: 45,
                distanceKm: 21.3,
                kcal: 480,
                createdAt: .distantPast,
                updatedAt: .distantPast
            )
        }
    }

    static var swims: [SwimWorkout] {
        days.enumerated().map { index, day in
            SwimWorkout(
                id: "placeholder-swim-\(index)",
                clientRequestID: nil,
                performedOn: day,
                notes: nil,
                durationMin: 40,
                distanceM: 1500,
                poolLengthM: 25,
                kcal: nil,
                createdAt: .distantPast,
                updatedAt: .distantPast
            )
        }
    }

    static var weighIns: [Bodyweight] {
        days.enumerated().map { index, day in
            Bodyweight(id: "placeholder-weight-\(index)", measuredOn: day, weightKg: 80.0, notes: nil, createdAt: .distantPast)
        }
    }

    static var trend: TrendResponse? {
        let points = days.reversed().enumerated().map { index, day in
            TrendPoint(id: "placeholder-point-\(index)", measuredOn: day, weightKg: 80.0 - Double(index) * 0.2, notes: nil)
        }
        guard let first = points.first, let last = points.last else { return nil }
        return TrendResponse(
            from: first.measuredOn,
            to: last.measuredOn,
            points: points,
            latest: last,
            deltaKg: -0.2,
            windowDeltaKg: -0.8,
            slopeKgPerWeek: -0.2
        )
    }

    /// Fixed dates, newest first, so the rows have the width of real dates.
    private static var days: [CalendarDate] {
        (0..<rowCount).compactMap { CalendarDate(year: 2026, month: 11, day: 28 - $0 * 3) }
    }
}

extension View {
    /// Draws sample content as grey shapes while the first load runs. It has no shimmer, so Reduce
    /// Motion has nothing to stop. VoiceOver reads "Lädt" instead of the sample values.
    func loadingPlaceholder(_ active: Bool = true) -> some View {
        modifier(LoadingPlaceholder(active: active))
    }
}

private struct LoadingPlaceholder: ViewModifier {
    let active: Bool

    func body(content: Content) -> some View {
        if active {
            content
                .redacted(reason: .placeholder)
                .allowsHitTesting(false)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Lädt")
        } else {
            content
        }
    }
}

/// A first load that failed. A failed refresh keeps the content and shows an alert instead.
struct LoadFailedView: View {
    let error: APIError
    let retry: () async -> Void

    var body: some View {
        ContentUnavailableView {
            Label("Nicht geladen", systemImage: "wifi.exclamationmark")
        } description: {
            Text(error.userMessage)
        } actions: {
            Button("Erneut") { Task { await retry() } }
                .buttonStyle(.glass)
        }
    }
}
