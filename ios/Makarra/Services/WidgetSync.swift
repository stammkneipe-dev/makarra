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
    /// Shared by every `WidgetSync` instance: sign-out bumps it before clearing, so a refresh
    /// already in flight drops its result instead of restoring the old account (finding #16).
    private static var generation: UInt64 = 0
    /// Serializes reminder commits so a late refresh can never reschedule after a sign-out clear.
    private static var reminderTail: Task<Void, Never> = Task {}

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
        #if MAKARRA_DEVICE_TEST_HOST
        return
        #else
        guard let owner = app.ownerScope else { return }
        let epoch = Self.generation
        async let weeks = try? app.send(.weeks(1), visible: false)
        async let trend = try? app.send(.trend(weeks: 26), visible: false)
        let (loadedWeeks, loadedTrend) = await (weeks, trend)
        guard loadedWeeks != nil || loadedTrend != nil else { return }
        guard epoch == Self.generation, app.ownerScope == owner else { return }
        let existing = store.load()
        let sameOwner = existing?.owner == owner
        var snapshot = WidgetSnapshot(
            week: sameOwner ? existing?.week : nil,
            weight: sameOwner ? existing?.weight : nil,
            updatedAt: now(),
            owner: owner
        )
        if let loadedWeeks { snapshot.week = Self.week(loadedWeeks, now: now()) }
        if let loadedTrend { snapshot.weight = Self.weight(loadedTrend) }
        let fresh = snapshot
        store.save(fresh)
        reload()
        let reminder = self.reminder
        await Self.enqueueReminder {
            guard epoch == Self.generation, self.app.ownerScope == owner else { return }
            await reminder.update(for: fresh.week, enabled: ReminderPreference.isOn())
        }
        #endif
    }

    /// Sign-out: the widgets must not keep showing an account that is gone.
    func clear() async {
        #if MAKARRA_DEVICE_TEST_HOST
        return
        #else
        Self.generation &+= 1
        store.clear()
        reload()
        let reminder = self.reminder
        await Self.enqueueReminder {
            await reminder.update(for: nil, enabled: false)
        }
        #endif
    }

    private static func enqueueReminder(_ work: @escaping @MainActor () async -> Void) async {
        let previous = reminderTail
        let next = Task { @MainActor in
            await previous.value
            await work()
        }
        reminderTail = next
        await next.value
    }

    /// The week row for the current Berlin week. A cached response whose last row is an older
    /// week becomes a fresh zero ring for this week instead of showing last week's count.
    static func week(_ response: WeeksResponse, now: Date = Date()) -> WidgetSnapshot.Week? {
        guard let monday = WidgetSnapshot.Week.monday(of: now) else { return nil }
        guard let current = response.weeks.last(where: { $0.weekStart.description == monday }) else {
            return .init(strengthDone: 0, target: response.target, rides: 0, weekStart: monday)
        }
        return .init(
            strengthDone: current.strengthSessions,
            target: response.target,
            rides: current.bikeSessions,
            weekStart: monday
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
    /// The synchronous notification-center XPC calls can block a thread indefinitely when the
    /// system daemon is slow (for example in a test host). Commit off the main actor with a bounded
    /// wait so widget sync can never freeze the UI or the serialized reminder queue.
    static let commitTimeout: Duration = .seconds(2)

    func update(for week: WidgetSnapshot.Week?, enabled: Bool) async {
        #if MAKARRA_DEVICE_TEST_HOST
        return
        #else
        let plan = ReminderPlan.make(week: week, enabled: enabled)
        let identifier = Self.identifier
        let task = Task.detached(priority: .utility) {
            let center = UNUserNotificationCenter.current()
            center.removePendingNotificationRequests(withIdentifiers: [identifier])
            guard let plan else { return }
            let content = UNMutableNotificationContent()
            content.title = plan.title
            content.body = plan.body
            content.sound = .default
            let trigger = UNCalendarNotificationTrigger(dateMatching: ReminderPlan.triggerComponents(for: plan.fireDate), repeats: false)
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                center.add(UNNotificationRequest(identifier: identifier, content: content, trigger: trigger)) { _ in
                    continuation.resume()
                }
            }
        }
        _ = await TaskTimeout.completed(timeout: Self.commitTimeout) {
            await task.value
        }
        #endif
    }

    func requestPermission() async -> Bool {
        #if MAKARRA_DEVICE_TEST_HOST
        return false
        #else
        let granted = try? await TaskTimeout.value(timeout: .seconds(120)) {
            try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        }
        return granted ?? false
        #endif
    }
}

/// Whether and what to remind. Pure, so tests cover every case without the notification center.
struct ReminderPlan: Equatable, Sendable {
    let title: String
    let body: String
    /// The exact Sunday 18:00 Berlin instant of the stats week. Scheduling this date (not just
    /// weekday and hour) prevents a late-Sunday refresh from firing next week with last week's
    /// deficit (finding #48).
    let fireDate: Date

    /// Sunday 18:00 local time, kept for the weekday and hour contract.
    static let sundayEvening = DateComponents(hour: 18, minute: 0, weekday: 1)

    static func make(week: WidgetSnapshot.Week?, enabled: Bool, now: Date = Date()) -> ReminderPlan? {
        guard enabled, let week, !week.metTarget else { return nil }
        let open = week.target - week.strengthDone
        guard open > 0 else { return nil }
        // The stats must be this Berlin week, and its Sunday 18:00 must still be ahead.
        guard let monday = WidgetSnapshot.Week.monday(of: now), week.weekStart == monday,
              let fireDate = sundayEveningDate(weekStart: week.weekStart), fireDate > now
        else { return nil }
        return ReminderPlan(
            title: String(localized: "Kraft-Ziel noch offen"),
            body: String(localized: "Diese Woche fehlt noch \(open) Krafttraining."),
            fireDate: fireDate
        )
    }

    /// Sunday 18:00 Europe/Berlin of the ISO week starting on `weekStart`.
    static func sundayEveningDate(weekStart: String) -> Date? {
        guard let start = CalendarDate(weekStart), let sunday = start.adding(days: 6) else { return nil }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Berlin") ?? .current
        return calendar.date(from: DateComponents(year: sunday.year, month: sunday.month, day: sunday.day, hour: 18, minute: 0, second: 0))
    }

    static func triggerComponents(for fireDate: Date) -> DateComponents {
        var calendar = Calendar(identifier: .gregorian)
        let zone = TimeZone(identifier: "Europe/Berlin") ?? .current
        calendar.timeZone = zone
        var components = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: fireDate)
        components.calendar = calendar
        components.timeZone = zone
        return components
    }
}

/// The Einstellungen switch, stored on the device. Off until Henry turns it on.
enum ReminderPreference {
    static let key = "weeklyReminderEnabled"

    static func isOn(in defaults: UserDefaults = .standard) -> Bool {
        defaults.bool(forKey: key)
    }
}
