import SwiftUI

struct WorkoutRow: View {
    let workout: Workout
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Theme.Space.row))
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            layout {
                WorkoutDiscipline(workout: workout)
                    .labelStyle(.titleAndIcon)
                    .font(.subheadline.bold())
                if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                Text(workout.performedOn.name())
                    .font(.subheadline)
                    .foregroundStyle(Color.inkSecondary)
            }
            Text(summary)
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(Color.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, Theme.Space.row)
    }

    private var summary: String {
        switch workout {
        case .strength(let strength): LogFormat.strength(strength)
        case .bike(let ride): LogFormat.ride(ride)
        case .swim(let swim): LogFormat.swim(swim)
        }
    }
}

struct WorkoutDiscipline: View {
    let workout: Workout

    var body: some View {
        switch workout {
        case .strength:
            Label("KRAFT", systemImage: "dumbbell.fill").foregroundStyle(Color.kraftInk)
        case .bike:
            Label("RAD", systemImage: "bicycle").foregroundStyle(Color.radInk)
        case .swim:
            Label("SCHWIMMEN", systemImage: "figure.pool.swim").foregroundStyle(Color.wasser)
        }
    }
}

extension View {
    /// Shows a model's read-only error and hands the dismissal back through `clear`.
    func logErrorAlert(_ error: APIError?, clear: @escaping () -> Void) -> some View {
        modifier(LogErrorAlert(error: error, clear: clear))
    }
}

/// The alert is bound to its own copy of the error, so it can be item-driven without the
/// models exposing a setter.
private struct LogErrorAlert: ViewModifier {
    let error: APIError?
    let clear: () -> Void
    @State private var shown: APIError?

    func body(content: Content) -> some View {
        content
            .alert("Fehler", item: $shown) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text(error.userMessage)
            }
            .onChange(of: error, initial: true) { _, next in shown = next }
            .onChange(of: shown) { _, next in
                if next == nil, error != nil { clear() }
            }
    }
}

extension Workout: Hashable {
    func hash(into hasher: inout Hasher) {
        hasher.combine(id)
    }
}

extension CalendarDate {
    /// The Monday of this date's ISO week.
    var isoWeekStart: CalendarDate {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        guard let date = calendar.date(from: DateComponents(year: year, month: month, day: day)) else { return self }
        let weekday = calendar.component(.weekday, from: date)
        return adding(days: -((weekday + 5) % 7)) ?? self
    }
}
