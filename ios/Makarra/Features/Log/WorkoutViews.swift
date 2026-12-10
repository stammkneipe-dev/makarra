import SwiftUI

/// One workout in a list: date, a Kraft, Rad, or Schwimmen badge, and a short line.
struct WorkoutRow: View {
    let workout: Workout
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        layout {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(workout.performedOn.name())
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                Badge(workout: workout)
            }
            Text(summary)
                .typeRole(.subhead)
                .foregroundStyle(Color.ink)
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? 4 : 2)
            Spacer(minLength: 0)
        }
        .padding(.vertical, Theme.Space.unit)
    }

    /// Side by side the summary gets squeezed to a few letters at accessibility sizes.
    private var layout: AnyLayout {
        dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.row))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: Theme.Space.cardGap))
    }

    private var summary: String {
        switch workout {
        case .strength(let strength): LogFormat.strength(strength)
        case .bike(let ride): LogFormat.ride(ride)
        case .swim(let swim): LogFormat.swim(swim)
        }
    }
}

private struct Badge: View {
    let workout: Workout

    var body: some View {
        let (title, text, fill): (String, Color, Color) = switch workout {
        case .strength: (String(localized: "KRAFT"), .kraftInk, .kraftSoft)
        case .bike: (String(localized: "RAD"), .radInk, .radSoft)
        case .swim: (String(localized: "SCHWIMMEN"), .wasser, .wasserSoft)
        }
        Text(title)
            .typeRole(.footnote)
            .foregroundStyle(text)
            .padding(.horizontal, Theme.Space.row)
            .padding(.vertical, 2)
            .background(fill, in: RoundedRectangle(cornerRadius: Theme.Radius.chip))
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
