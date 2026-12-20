import Foundation

/// Whether a series change lasts or applies to one week only.
enum PlanSeriesScope: String, CaseIterable, Identifiable, Sendable {
    case permanent
    case week

    var id: String { rawValue }

    var title: String {
        switch self {
        case .permanent: String(localized: "Dauerhaft")
        case .week: String(localized: "Nur diese Woche")
        }
    }

    /// The body's `week_start`: the current Berlin week's Monday, nil for a permanent change.
    func weekStart(today: CalendarDate) -> CalendarDate? {
        self == .week ? today.isoWeekStart : nil
    }
}

/// Wording of the series preview, so the sheet shows concrete days and units instead of a count.
enum PlanSeriesText {
    static func reason(_ reason: String) -> String {
        switch reason {
        case "today": String(localized: "Heute bleibt bestehen")
        case "past": String(localized: "Vergangenheit · bleibt")
        case "started": String(localized: "Gestartet · gesperrt")
        case "edited": String(localized: "Manuell angepasst · gesperrt")
        case "status": String(localized: "Erledigt oder übersprungen")
        case "unchanged": String(localized: "Bleibt")
        case "weekday_changed": String(localized: "Tag geändert")
        case "exercise_changed": String(localized: "Übungen geändert")
        default: reason
        }
    }

    /// "Heute bleibt bestehen. Erster Wechsel: Mi, 20. → Do, 21." or just the first move.
    static func headline(_ preview: PlanSeriesPreview, scope: PlanSeriesScope) -> String {
        var parts: [String] = []
        if scope == .week {
            parts.append(String(localized: "Nur diese Woche ab \(preview.today.name(.abbreviated))."))
        }
        if preview.entries.contains(where: { $0.reason == "today" }) {
            parts.append(String(localized: "Heute bleibt bestehen."))
        }
        if let first = preview.entries.first(where: \.moves) {
            parts.append(String(localized: "Erster Wechsel: \(first.fromWeekday.short), \(first.fromOn.day). → \(first.toWeekday.short), \(first.toOn.day)."))
        } else if preview.entries.allSatisfy({ $0.action == "keep" }) {
            parts.append(String(localized: "Keine Einheit wird verschoben."))
        }
        return parts.joined(separator: " ")
    }

    /// "Mi, 13. → Do, 14. · Ganzkörper B".
    static func moved(_ entry: PlanSeriesEntry) -> String {
        "\(entry.fromWeekday.short), \(entry.fromOn.day). → \(entry.toWeekday.short), \(entry.toOn.day). · \(entry.title)"
    }

    /// "Ausgelassen: Do, 24. · Ganzkörper B" for a plan the user left out.
    static func skipped(_ entry: PlanSeriesEntry) -> String {
        String(localized: "Ausgelassen: \(entry.fromOn.name(.abbreviated)) · \(entry.title)")
    }

    static func kept(_ entry: PlanSeriesEntry) -> String {
        "\(entry.fromOn.name(.abbreviated)) · \(entry.title) · \(reason(entry.reason))"
    }

    static func created(_ create: PlanSeriesCreate) -> String {
        String(localized: "Neu: \(create.plannedOn.name(.abbreviated)) · \(create.title)")
    }

    static func conflict(_ conflict: PlanSeriesConflict) -> String {
        String(localized: "Belegt: \(conflict.targetOn.name(.abbreviated))")
    }
}
