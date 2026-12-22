import Foundation
import Observation

/// The profile access in the top-right corner and the profile page: the signed-in name, its
/// initials, the weekly goal and the latest real numbers. It reads the same `Profile` the
/// Einstellungen edit; nothing here is invented when a value is missing.
@MainActor
@Observable
final class ProfileModel {
    private(set) var profile: Profile?
    private(set) var recent: [Workout] = []
    /// The Strava connection; nil while the feature is off or the read failed.
    private(set) var strava: StravaConnection?
    private(set) var loading = false
    var error: APIError?

    @ObservationIgnored private let app: LoginState

    init(app: LoginState) {
        self.app = app
    }

    var displayName: String { profile?.displayName ?? "" }

    /// Two letters at most; empty without a name, so the button shows a neutral person instead.
    var initials: String { Self.initials(from: displayName) }

    static func initials(from name: String) -> String {
        let letters = name.split(whereSeparator: \.isWhitespace).prefix(2).compactMap(\.first)
        return String(letters).uppercased()
    }

    func load() async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        do {
            profile = try await app.send(.profile)
            recent = try await app.send(.sessions(limit: 3)).sessions
            error = nil
        } catch {
            self.error = error
        }
        await loadStrava()
    }

    /// A separate read with its own failure: an unreachable Strava endpoint hides the section
    /// but never blocks the profile.
    func loadStrava() async {
        do {
            strava = try await app.send(Endpoint<StravaConnection>.stravaConnection)
        } catch {
            strava = nil
        }
    }
}
