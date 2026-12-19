import Foundation

/// What the widgets show, written by the app into the App Group container. Widgets never call the
/// API and never see the token; they only read this file.
struct WidgetSnapshot: Codable, Sendable, Equatable {
    struct Week: Codable, Sendable, Equatable {
        let strengthDone: Int
        let target: Int
        let rides: Int
        /// Monday of the ISO week, `YYYY-MM-DD`. Lets a widget tell that the week rolled over.
        let weekStart: String

        var metTarget: Bool { strengthDone >= target }

        /// Last week's numbers must not survive into Monday while the app stays closed: a week
        /// that started before the current one shows zero sessions against the same target.
        func current(now: Date) -> Week {
            guard let monday = Self.monday(of: now), monday != weekStart else { return self }
            return Week(strengthDone: 0, target: target, rides: 0, weekStart: monday)
        }

        static func monday(of date: Date) -> String? {
            var calendar = Calendar(identifier: .iso8601)
            calendar.timeZone = TimeZone(identifier: "Europe/Berlin") ?? .current
            guard let start = calendar.dateInterval(of: .weekOfYear, for: date)?.start else { return nil }
            let parts = calendar.dateComponents([.year, .month, .day], from: start)
            guard let year = parts.year, let month = parts.month, let day = parts.day else { return nil }
            return String(format: "%04d-%02d-%02d", year, month, day)
        }

        /// 0...1 for the ring; a zero target counts as met.
        var fraction: Double {
            guard target > 0 else { return 1 }
            return min(1, Double(strengthDone) / Double(target))
        }
    }

    struct Weight: Codable, Sendable, Equatable {
        let kg: Double
        let measuredOn: String
        /// Change against the previous weigh-in; nil with only one.
        let deltaKg: Double?
    }

    var week: Week?
    var weight: Weight?
    let updatedAt: Date
    /// Hash of the bearer token that wrote the snapshot. A new account never inherits another
    /// account's remaining field or reminder (finding #16).
    var owner: String? = nil

    static let fileName = "widget-snapshot.json"

    /// Placeholder for the widget gallery and previews.
    static let sample = WidgetSnapshot(
        week: Week(strengthDone: 2, target: 3, rides: 1, weekStart: "2026-11-30"),
        weight: Weight(kg: 78.4, measuredOn: "2026-12-01", deltaKg: -0.3),
        updatedAt: Date(timeIntervalSince1970: 1_796_000_000)
    )
}

/// Reads and writes the snapshot file. A missing container or a broken file means "no data yet".
struct WidgetSnapshotStore: Sendable {
    let url: URL?

    init(containerURL: URL? = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: AppIdentifiers.appGroup)) {
        url = containerURL?.appending(path: WidgetSnapshot.fileName)
    }

    func load() -> WidgetSnapshot? {
        guard let url, let data = try? Data(contentsOf: url) else { return nil }
        return try? Self.decoder.decode(WidgetSnapshot.self, from: data)
    }

    func save(_ snapshot: WidgetSnapshot) {
        guard let url, let data = try? Self.encoder.encode(snapshot) else { return }
        try? data.write(to: url, options: .atomic)
    }

    func clear() {
        guard let url else { return }
        try? FileManager.default.removeItem(at: url)
    }

    private static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        return encoder
    }()

    private static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }()
}

enum WidgetKind {
    static let week = "dev.stammkneipe.makarra.widget.week"
    static let weight = "dev.stammkneipe.makarra.widget.weight"
}
