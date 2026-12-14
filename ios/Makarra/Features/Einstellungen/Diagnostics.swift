import Foundation

/// What "Über & Diagnose" shows and copies: what is installed and how sync stands.
/// The snapshot carries kinds and counts only — never the token value, the email or a user id.
struct DiagnosticsSnapshot: Sendable, Equatable {
    var appVersion: String
    var appBuild: String
    /// The watch's version as its newest command batch named it; nil until one arrived this launch.
    var watchVersion: String?
    var watchSupported: Bool
    var watchReachable: Bool
    /// Host only, no scheme, port or path.
    var serverHost: String
    var lastSuccessfulSync: Date?
    /// Nil on iOS: the phone keeps no outbox rows (posts go out at once, a failed finish retries
    /// from the persisted draft; the watch keeps its own taps). Android counts its Room outbox.
    var pendingOutboxCount: Int?
    var parkedOutboxCount: Int?
    var signInKind: SignInKind
    var osVersion: String
    var deviceModel: String

    var appText: String { "\(appVersion) (\(appBuild))" }

    func watchVersionText(_ labels: DiagnosticsLabels) -> String {
        guard watchSupported else { return labels.unavailable }
        return watchVersion ?? labels.unknown
    }

    func watchConnectedText(_ labels: DiagnosticsLabels) -> String {
        guard watchSupported else { return labels.unavailable }
        return watchReachable ? labels.connected : labels.notReachable
    }

    func lastSyncText(_ labels: DiagnosticsLabels) -> String {
        lastSuccessfulSync?.formatted(date: .abbreviated, time: .shortened) ?? labels.never
    }

    func pendingText(_ labels: DiagnosticsLabels) -> String {
        pendingOutboxCount.map { $0.formatted() } ?? labels.unavailable
    }

    func parkedText(_ labels: DiagnosticsLabels) -> String {
        parkedOutboxCount.map { $0.formatted() } ?? labels.unavailable
    }

    func signInText(_ labels: DiagnosticsLabels) -> String {
        switch signInKind {
        case .appSession: labels.appSession
        case .apiKey: labels.apiKey
        case .unknown: labels.unknown
        }
    }

    /// The plain-text summary the "Kopieren" button puts on the clipboard for support.
    func summary(labels: DiagnosticsLabels) -> String {
        [
            labels.title,
            "\(labels.app): \(appText)",
            "\(labels.watchApp): \(watchVersionText(labels))",
            "\(labels.watchConnected): \(watchConnectedText(labels))",
            "\(labels.server): \(serverHost)",
            "\(labels.lastSync): \(lastSyncText(labels))",
            "\(labels.pending): \(pendingText(labels))",
            "\(labels.parked): \(parkedText(labels))",
            "\(labels.signIn): \(signInText(labels))",
            "\(labels.os): \(osVersion)",
            "\(labels.device): \(deviceModel)",
        ].joined(separator: "\n")
    }
}

/// Whether the stored token is the app's own (`ft_`, from the account sign-in) or a Talos API key
/// (`stk_v1_`, pasted for a coach bot). Only the kind is ever shown, never the value.
enum SignInKind: Sendable, Equatable {
    case appSession
    case apiKey
    case unknown

    static func from(_ token: APIToken?) -> SignInKind {
        guard let token else { return .unknown }
        return token.value.hasPrefix("stk_v1_") ? .apiKey : .appSession
    }
}

/// The row and summary labels in the app's language, so tests can build a summary with fake labels.
struct DiagnosticsLabels: Sendable, Equatable {
    var title: String
    var app: String
    var watchApp: String
    var watchConnected: String
    var server: String
    var lastSync: String
    var pending: String
    var parked: String
    var signIn: String
    var os: String
    var device: String
    var copy: String
    var copied: String
    var unknown: String
    var unavailable: String
    var never: String
    var connected: String
    var notReachable: String
    var appSession: String
    var apiKey: String
    var footer: String

    static var localized: DiagnosticsLabels {
        DiagnosticsLabels(
            title: String(localized: "Über & Diagnose"),
            app: String(localized: "App"),
            watchApp: String(localized: "Watch-App"),
            watchConnected: String(localized: "Watch verbunden"),
            server: String(localized: "Server"),
            lastSync: String(localized: "Letzte Synchronisierung"),
            pending: String(localized: "Ausstehende Sendungen"),
            parked: String(localized: "Geparkte Sendungen"),
            signIn: String(localized: "Anmeldung"),
            os: String(localized: "iOS"),
            device: String(localized: "diagnostics.device", defaultValue: "Gerät"),
            copy: String(localized: "Kopieren"),
            copied: String(localized: "Kopiert"),
            unknown: String(localized: "Unbekannt"),
            unavailable: String(localized: "Nicht verfügbar"),
            never: String(localized: "Noch nie"),
            connected: String(localized: "Verbunden"),
            notReachable: String(localized: "Nicht erreichbar"),
            appSession: String(localized: "App-Sitzung"),
            apiKey: String(localized: "API-Schlüssel"),
            footer: String(localized: "Enthält kein Token, keine E-Mail und keine Nutzer-ID.")
        )
    }
}

/// The last moment a signed-in API call succeeded, kept in UserDefaults so the diagnostics can say
/// how sync stands even after a relaunch. Written by `LoginState` on every successful send.
enum SyncStamp {
    static let key = "makarra.diagnostics.lastSyncAt"

    static var lastSync: Date? {
        UserDefaults.standard.object(forKey: key) as? Date
    }

    static func record(now: Date = Date()) {
        UserDefaults.standard.set(now, forKey: key)
    }
}

extension APIServer {
    /// Host only, for the diagnostics text; never the full URL with port or path.
    var diagnosticsHost: String {
        switch self {
        case .production: "makarra.stammkneipe.dev"
        #if DEBUG
        case .loopback: "127.0.0.1"
        #endif
        }
    }
}

enum DiagnosticsBuilder {
    @MainActor
    static func make(app: LoginState) -> DiagnosticsSnapshot {
        let info = Bundle.main.infoDictionary
        let channel = SystemWatchChannel.shared
        return DiagnosticsSnapshot(
            appVersion: info?["CFBundleShortVersionString"] as? String ?? "?",
            appBuild: info?["CFBundleVersion"] as? String ?? "?",
            watchVersion: PhoneWatchLink.shared.lastWatchVersion,
            watchSupported: channel.watchSupported,
            watchReachable: channel.watchReachable,
            serverHost: app.server.diagnosticsHost,
            lastSuccessfulSync: SyncStamp.lastSync,
            pendingOutboxCount: nil,
            parkedOutboxCount: nil,
            signInKind: app.signInKind,
            osVersion: osText(ProcessInfo.processInfo.operatingSystemVersion),
            deviceModel: machineIdentifier()
        )
    }

    private static func osText(_ version: OperatingSystemVersion) -> String {
        let base = "\(version.majorVersion).\(version.minorVersion)"
        return version.patchVersion > 0 ? "\(base).\(version.patchVersion)" : base
    }

    /// The hardware identifier (`iPhone17,2`), which names the model for support; the user-set
    /// device name is personal and stays out of the diagnostics.
    private static func machineIdentifier() -> String {
        var info = utsname()
        uname(&info)
        let bytes = withUnsafeBytes(of: &info.machine) { Array($0) }
        return String(bytes: bytes.prefix { $0 != 0 }, encoding: .utf8) ?? "?"
    }
}
