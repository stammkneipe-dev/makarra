import Foundation
import UserNotifications

/// Rings when a rest ends while the app is in the background or the phone is locked.
protocol RestNotifier: Sendable {
    func schedule(at date: Date, title: String, body: String) async
    func cancel() async
}

struct SystemRestNotifier: RestNotifier {
    private static let identifier = "rest-timer"

    func schedule(at date: Date, title: String, body: String) async {
        let center = UNUserNotificationCenter.current()
        if await center.notificationSettings().authorizationStatus == .notDetermined {
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
        }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        // Breaks through a Focus; needs the time-sensitive entitlement in Makarra.entitlements.
        content.interruptionLevel = .timeSensitive
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(1, date.timeIntervalSinceNow), repeats: false)
        center.removePendingNotificationRequests(withIdentifiers: [Self.identifier])
        try? await center.add(UNNotificationRequest(identifier: Self.identifier, content: content, trigger: trigger))
    }

    func cancel() async {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.identifier])
    }
}
