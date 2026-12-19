import Foundation
import UserNotifications

/// Rings when a rest ends while the app is in the background or the phone is locked.
protocol RestNotifier: Sendable {
    func schedule(at date: Date, title: String, body: String) async
    func cancel() async
}

/// Serializes scheduling and cancellation by generation (#46): a schedule suspended on the
/// permission prompt or settings cannot resurrect after a skip or finish, add a request after a
/// later cancellation, or deliver an already expired rest. Every add is reconciled with the
/// latest generation afterwards, so the last call always wins.
actor SystemRestNotifier: RestNotifier {
    private static let identifier = "rest-timer"
    private var generation = 0

    func schedule(at date: Date, title: String, body: String) async {
        generation += 1
        let mine = generation
        guard date > Date() else { return }
        let center = UNUserNotificationCenter.current()
        if await center.notificationSettings().authorizationStatus == .notDetermined {
            _ = try? await TaskTimeout.value(timeout: .seconds(120)) {
                try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
            }
        }
        guard mine == generation else { return }
        let remaining = date.timeIntervalSinceNow
        guard remaining > 0 else { return }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        // Not time-sensitive: that capability cannot be enabled for the app ID through the App Store
        // Connect API, and automatic signing from the agent shell has no Xcode account to add it.
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(1, remaining), repeats: false)
        center.removePendingNotificationRequests(withIdentifiers: [Self.identifier])
        guard mine == generation else { return }
        try? await center.add(UNNotificationRequest(identifier: Self.identifier, content: content, trigger: trigger))
        // Reconcile after add: a skip that landed while `add` was in flight removes the request.
        if mine != generation {
            UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.identifier])
        }
    }

    func cancel() async {
        generation += 1
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.identifier])
    }
}
