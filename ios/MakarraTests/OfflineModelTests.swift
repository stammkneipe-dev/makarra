import Foundation
import Testing
@testable import Makarra

/// Issue #203: a screen model loads the last successful responses after an offline relaunch.
@Suite("Offline models")
@MainActor
struct OfflineModelTests {
    private let token = "ft_" + String(repeating: "a", count: 43)
    private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#

    /// Answers by path; `offline` makes every request fail like airplane mode.
    private final class PathTransport: HTTPTransport, @unchecked Sendable {
        var offline = false
        let bodies: [String: String]

        init(bodies: [String: String]) {
            self.bodies = bodies
        }

        func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
            if offline { throw URLError(.notConnectedToInternet) }
            let url = request.url ?? URL(fileURLWithPath: "/")
            let body = bodies[url.path()] ?? #"{"error":{"code":"not_found","message":"No such route."}}"#
            let status = bodies[url.path()] == nil ? 404 : 200
            let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
            return (Data(body.utf8), response ?? URLResponse())
        }
    }

    private final class MemoryVault: TokenVault, @unchecked Sendable {
        var stored: String?
        init(_ stored: String? = nil) { self.stored = stored }
        func token() throws(TokenStoreError) -> String? { stored }
        func save(_ token: String) throws(TokenStoreError) { stored = token }
        func delete() throws(TokenStoreError) { stored = nil }
    }

    @Test func kraftStatsShowTheLastLoadedWeekOffline() async {
        let cache = OfflineCache(directory: FileManager.default.temporaryDirectory
            .appending(path: "OfflineModelTests-\(UUID().uuidString)", directoryHint: .isDirectory))
        defer { cache.removeAll() }
        let vault = MemoryVault()
        let transport = PathTransport(bodies: [
            "/api/profile": profileJSON,
            "/api/stats/weeks": Fixture.weeks,
            "/api/sessions": Fixture.sessionList,
            "/api/stats/progression": #"{"exercises":[]}"#,
            "/api/plans": #"{"plans":[]}"#,
            "/api/stats/muscles": #"{"weeks":[],"summary":[]}"#,
        ])

        let online = LoginState(vault: vault, cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        _ = await online.signIn(pasted: token)
        let live = KraftStatsModel(app: online)
        await live.load()
        #expect(live.weeks != nil)

        transport.offline = true
        let offline = LoginState(vault: vault, cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        await offline.restore()
        let cached = KraftStatsModel(app: offline)
        await cached.load()

        #expect(offline.state == .offline)
        #expect(cached.weeks?.weeks.count == 3)
        #expect(offline.cachedAt != nil)
    }
}
