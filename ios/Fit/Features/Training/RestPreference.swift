import Foundation

/// The rest for sets that bring none from a plan: free training and exercises added during a
/// workout. Stored on this device; plan sets keep the rest the coach wrote.
enum RestPreference {
    static let key = "defaultRestSeconds"
    static let defaultSeconds = WorkoutDraft.defaultRestSeconds
    static let range = 30...600
    static let step = 15

    static func seconds(in defaults: UserDefaults = .standard) -> Int {
        let stored = defaults.integer(forKey: key)
        return range.contains(stored) ? stored : defaultSeconds
    }

    static func label(_ seconds: Int) -> String {
        "\(seconds / 60):" + String(format: "%02d", seconds % 60)
    }
}
