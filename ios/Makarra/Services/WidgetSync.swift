import Foundation
import UserNotifications
import WidgetKit

/// Keeps the widget snapshot and the Sunday reminder in step with the server. Called after each
/// load and each write in the app; failures leave the previous snapshot in place.
@MainActor
final class WidgetSync {
    private let app: LoginState
    private let store: WidgetSnapshotStore
    private let reminder: any WeeklyReminder
    private let reload: @MainActor () -> Void
    private let now: @Sendable () -> Date

    init(
        app: LoginState,
        store: WidgetSnapshotStore = WidgetSnapshotStore(),
        reminder: any WeeklyReminder = SystemWeeklyReminder(),
        reload: @escaping @MainActor () -> Void = { WidgetCenter.shared.reloadAllTimelines() },
        now: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.app = app
        self.store = store
        self.reminder = reminder
        self.reload = reload
        self.now = now
    }

    /// Fetches this week and the latest weight, writes the snapshot, reloads the widgets, and
    /// reschedules the reminder.
    func refresh() async {
        async let weeks = try? app.send(.weeks(1))
        async let trend = try? app.send(.trend(weeks: 26))
        let (loadedWeeks, loadedTrend) = await (weeks, trend)
        var snapshot = store.load() ?? WidgetSnapshot(week: nil, weight: nil, updatedAt: now())
        if let loadedWeeks { snapshot.week = Self.week(loadedWeeks) }
        if let loadedTrend { snapshot.weight = Self.weight(loadedTrend) }
        guard loadedWeeks != nil || loadedTrend != nil else { return }
        let fresh = WidgetSnapshot(week: snapshot.week, weight: snapshot.weight, updatedAt: now())
        store.save(fresh)
        reload()
        await reminder.update(for: fresh.week, enabled: ReminderPreference.isOn())
    }

    /// Sign-out: the widgets must not keep showing an account that is gone.
    func clear() async {
        store.clear()
        reload()
        await reminder.update(for: nil, enabled: false)
    }

    static func week(_ response: WeeksResponse) -> WidgetSnapshot.Week? {
        guard let current = response.weeks.last else { return nil }
        return .init(
            strengthDone: current.strengthSessions,
            target: response.target,
            rides: current.bikeSessions,
            weekStart: current.weekStart.description
        )
    }

    static func weight(_ trend: TrendResponse) -> WidgetSnapshot.Weight? {
        guard let latest = trend.latest else { return nil }
        return .init(kg: latest.weightKg, measuredOn: latest.measuredOn.description, deltaKg: trend.deltaKg)
    }
}

/// The Sunday 18:00 nudge while the strength target is still open.
protocol WeeklyReminder: Sendable {
    func update(for week: WidgetSnapshot.Week?, enabled: Bool) async
    /// Asks for notification permission; false when denied.
    func requestPermission() async -> Bool
}

struct SystemWeeklyReminder: WeeklyReminder {
    static let identifier = "weekly-strength-reminder"

    func update(for week: WidgetSnapshot.Week?, enabled: Bool) async {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [Self.identifier])
        guard let plan = ReminderPlan.make(week: week, enabled: enabled) else { return }
        let content = UNMutableNotificationContent()
        content.title = plan.title
        content.body = plan.body
        content.sound = .default
        let trigger = UNCalendarNotificationTrigger(dateMatching: ReminderPlan.sundayEvening, repeats: false)
        try? await center.add(UNNotificationRequest(identifier: Self.identifier, content: content, trigger: trigger))
    }

    func requestPermission() async -> Bool {
        let granted = try? await TaskTimeout.value(timeout: .seconds(120)) {
            try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        }
        return granted ?? false
    }
}

/// Whether and what to remind. Pure, so tests cover every case without the notification center.
struct ReminderPlan: Equatable {
    let title: String
    let body: String

    /// Sunday 18:00 local time. Non-repeating: each snapshot schedules the next one, so a met
    /// target cancels it and a new week brings it back.
    static let sundayEvening = DateComponents(hour: 18, minute: 0, weekday: 1)

    static func make(week: WidgetSnapshot.Week?, enabled: Bool) -> ReminderPlan? {
        guard enabled, let week, !week.metTarget else { return nil }
        let open = week.target - week.strengthDone
        return ReminderPlan(title: String(localized: "Kraft-Ziel noch offen"), body: String(localized: "Diese Woche fehlt noch \(open) Krafttraining."))
    }
}

/// The Einstellungen switch, stored on the device. Off until Henry turns it on.
enum ReminderPreference {
    static let key = "weeklyReminderEnabled"

    static func isOn(in defaults: UserDefaults = .standard) -> Bool {
        defaults.bool(forKey: key)
    }
}
