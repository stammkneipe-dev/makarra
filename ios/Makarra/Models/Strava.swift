import Foundation

/// The Worker's Strava connection state. It never carries a token or athlete id.
struct StravaConnection: Decodable, Sendable, Equatable {
    let enabled: Bool
    let connected: Bool
    let connectedAt: String?
    let scope: String?

    enum CodingKeys: String, CodingKey {
        case enabled
        case connected
        case scope
        case connectedAt = "connected_at"
    }
}

/// The dialog's visibility choice; the account default sends no field at all.
enum StravaVisibility: String, Codable, Sendable, CaseIterable, Identifiable {
    case accountDefault = "account_default"
    case followersOnly = "followers_only"
    case onlyMe = "only_me"

    var id: String { rawValue }
}

/// A confirmed start: the wall clock at the place of training plus its UTC offset.
struct StravaStartInput: Encodable, Sendable, Equatable {
    let local: String
    let utcOffsetS: Int?

    enum CodingKeys: String, CodingKey {
        case local
        case utcOffsetS = "utc_offset_s"
    }
}

struct StravaPreviewRequest: Encodable, Sendable, Equatable {
    let sessionID: String
    let start: StravaStartInput?
    let elapsedS: Int?

    enum CodingKeys: String, CodingKey {
        case sessionID = "session_id"
        case start
        case elapsedS = "elapsed_s"
    }
}

struct StravaExportRequest: Encodable, Sendable, Equatable {
    let sessionID: String
    let start: StravaStartInput?
    let elapsedS: Int?
    let visibility: StravaVisibility

    enum CodingKeys: String, CodingKey {
        case sessionID = "session_id"
        case start
        case elapsedS = "elapsed_s"
        case visibility
    }
}

/// The Worker's S1 preview: what is missing or wrong, or the approved summary.
struct StravaPreview: Decodable, Sendable, Equatable {
    enum Status: String, Decodable, Sendable {
        case incomplete
        case invalid
        case ready
    }

    struct Issue: Decodable, Sendable, Equatable {
        let field: String
        let problem: String
    }

    struct Start: Decodable, Sendable, Equatable {
        let local: String
        let utcOffsetS: Int
        let utc: String

        enum CodingKeys: String, CodingKey {
            case local
            case utc
            case utcOffsetS = "utc_offset_s"
        }
    }

    struct Summary: Decodable, Sendable, Equatable {
        let sport: String
        let title: String
        let start: Start
        let elapsedS: Int
        let distanceM: Double?

        enum CodingKeys: String, CodingKey {
            case sport
            case title
            case start
            case elapsedS = "elapsed_s"
            case distanceM = "distance_m"
        }
    }

    let status: Status
    let missing: [String]?
    let issues: [Issue]?
    let summary: Summary?
}

struct StravaPreviewResponse: Decodable, Sendable, Equatable {
    let preview: StravaPreview
}

/// One local export record; the status is the duplicate guard made visible.
struct StravaExportRecord: Decodable, Sendable, Equatable {
    enum Status: String, Decodable, Sendable {
        case pending
        case sent
        case unknown
        case failed
    }

    let id: String
    let sessionID: String
    let sportType: String
    let visibility: StravaVisibility
    let status: Status
    let stravaActivityID: String?
    let createdAt: String
    let updatedAt: String

    enum CodingKeys: String, CodingKey {
        case id
        case visibility
        case status
        case sessionID = "session_id"
        case sportType = "sport_type"
        case stravaActivityID = "strava_activity_id"
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

struct StravaExportResponse: Decodable, Sendable, Equatable {
    let record: StravaExportRecord

    enum CodingKeys: String, CodingKey {
        case record = "export"
    }
}

struct StravaDisconnected: Decodable, Sendable, Equatable {
    let disconnected: Bool
}

extension Endpoint where Response == StravaConnection {
    static var stravaConnection: Self { Endpoint(.get, ["api", "strava", "connection"]) }
}

extension Endpoint where Response == StravaPreviewResponse {
    static func stravaPreview(_ request: StravaPreviewRequest) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "strava", "preview"], body: try MakarraJSON.encode(request))
    }
}

extension Endpoint where Response == StravaExportResponse {
    static func stravaExport(_ request: StravaExportRequest) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "strava", "exports"], body: try MakarraJSON.encode(request))
    }

    static func stravaExportRecord(sessionID: String) -> Self {
        Endpoint(.get, ["api", "strava", "exports", sessionID])
    }
}

extension Endpoint where Response == StravaDisconnected {
    static var stravaDisconnect: Self { Endpoint(.delete, ["api", "strava", "connection"]) }
}

/// What the publish dialog holds: the confirmed start, the confirmed duration, the visibility.
/// It derives the wire values but never fills a missing fact from the session.
struct StravaExportDraft: Equatable, Sendable {
    let performedOn: CalendarDate
    var start: Date
    var elapsedMinutes: String
    var visibility: StravaVisibility = .accountDefault
    /// The zone of the confirmed wall clock; the device zone unless a test names one.
    var timeZone: TimeZone = .current

    init(
        performedOn: CalendarDate,
        start: Date,
        elapsedMinutes: String,
        visibility: StravaVisibility = .accountDefault,
        timeZone: TimeZone = .current
    ) {
        self.performedOn = performedOn
        self.start = start
        self.elapsedMinutes = elapsedMinutes
        self.visibility = visibility
        self.timeZone = timeZone
    }

    /// The performed day at a neutral 18:00 the user must check, in the device time zone.
    static func defaultStart(on day: CalendarDate, calendar: Calendar = .current) -> Date? {
        var components = DateComponents()
        components.year = day.year
        components.month = day.month
        components.day = day.day
        components.hour = 18
        components.minute = 0
        return calendar.date(from: components)
    }

    /// YYYY-MM-DDTHH:MM in the device zone, the wall clock the user sees in the picker.
    var localStart: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = timeZone
        formatter.dateFormat = "yyyy-MM-dd'T'HH:mm"
        return formatter.string(from: start)
    }

    /// Seconds east of UTC at that instant, so a DST change is part of the confirmed start.
    var utcOffsetSeconds: Int {
        timeZone.secondsFromGMT(for: start)
    }

    var startInput: StravaStartInput {
        StravaStartInput(local: localStart, utcOffsetS: utcOffsetSeconds)
    }

    /// Positive whole minutes only; empty means no value yet.
    var elapsedSeconds: Int? {
        guard let minutes = Int(elapsedMinutes), minutes > 0 else { return nil }
        return minutes * 60
    }

    func previewRequest(sessionID: String) -> StravaPreviewRequest {
        StravaPreviewRequest(sessionID: sessionID, start: startInput, elapsedS: elapsedSeconds)
    }

    func exportRequest(sessionID: String) -> StravaExportRequest {
        StravaExportRequest(sessionID: sessionID, start: startInput, elapsedS: elapsedSeconds, visibility: visibility)
    }
}
