import Foundation

/// What the app tells the Worker about itself in `X-Makarra-Client` (ADR-027). The watch app has no
/// API client, so only the phone process sends this.
struct ClientVersion: Sendable, Equatable {
    let platform: String
    let version: String
    let build: String

    /// `<platform>/<versionName> (<build>)`, the one format `src/domain/client-version.ts` parses.
    var headerValue: String { "\(platform)/\(version) (\(build))" }

    /// The running app: `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` from project.yml.
    static var current: ClientVersion {
        let info = Bundle.main.infoDictionary ?? [:]
        return ClientVersion(
            platform: "ios",
            version: info["CFBundleShortVersionString"] as? String ?? "0",
            build: info["CFBundleVersion"] as? String ?? "0"
        )
    }
}
