import Foundation
import Testing
@testable import Makarra

/// Issue #203: the per-user disk cache behind the offline read fallback.
@Suite("Offline cache")
struct OfflineCacheTests {
    private let date = Date(timeIntervalSince1970: 1_700_000_000)

    private func makeCache() -> OfflineCache {
        OfflineCache(directory: FileManager.default.temporaryDirectory
            .appending(path: "OfflineCacheTests-\(UUID().uuidString)", directoryHint: .isDirectory))
    }

    @Test func savesAndLoadsTheBodyWithItsDate() throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        #expect(cache.save(Data("one".utf8), for: "GET api/stats/weeks", scope: "a", at: date))

        let loaded = try #require(cache.load(for: "GET api/stats/weeks", scope: "a"))
        #expect(loaded.data == Data("one".utf8))
        #expect(abs(loaded.savedAt.timeIntervalSince(date)) < 0.001)
    }

    @Test func aLaterSaveReplacesTheEarlierOne() throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        cache.save(Data("old".utf8), for: "GET api/profile", scope: "a", at: date)
        cache.save(Data("new".utf8), for: "GET api/profile", scope: "a", at: date.addingTimeInterval(60))

        let loaded = try #require(cache.load(for: "GET api/profile", scope: "a"))
        #expect(loaded.data == Data("new".utf8))
        #expect(loaded.savedAt > date)
    }

    @Test func oneAccountNeverReadsAnothersEntry() {
        let cache = makeCache()
        defer { cache.removeAll() }
        cache.save(Data("henry".utf8), for: "GET api/profile", scope: "a")
        #expect(cache.load(for: "GET api/profile", scope: "b") == nil)
    }

    @Test func keepOnlyDropsThePreviousAccount() {
        let cache = makeCache()
        defer { cache.removeAll() }
        cache.save(Data("old".utf8), for: "GET api/profile", scope: "a")
        cache.keepOnly(scope: "b")
        #expect(cache.load(for: "GET api/profile", scope: "a") == nil)
    }

    @Test func removeAllClearsEveryAccount() {
        let cache = makeCache()
        cache.save(Data("one".utf8), for: "GET api/profile", scope: "a")
        cache.save(Data("two".utf8), for: "GET api/profile", scope: "b")
        cache.removeAll()
        #expect(cache.load(for: "GET api/profile", scope: "a") == nil)
        #expect(cache.load(for: "GET api/profile", scope: "b") == nil)
    }

    @Test func aMissingEntryIsNil() {
        let cache = makeCache()
        defer { cache.removeAll() }
        #expect(cache.load(for: "GET api/profile", scope: "a") == nil)
    }

    @Test func theScopeNeverContainsTheToken() {
        let token = "ft_" + String(repeating: "a", count: 43)
        let scope = OfflineCache.scope(for: token)
        #expect(scope != token)
        #expect(!scope.contains("ft_"))
        #expect(scope.count == 64)
    }
}
