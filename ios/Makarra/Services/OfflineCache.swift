import CryptoKit
import Foundation

/// One cached response and when it was stored, so a view can say how old it is.
struct CachedResponse: Equatable, Sendable {
    let data: Data
    let savedAt: Date
}

/// What `LoginState` needs from a cache of read responses. The app uses `OfflineCache`; tests and
/// intents that do not cache get `NoResponseCache`, so no hidden state is shared between them.
protocol ResponseCache: Sendable {
    @discardableResult
    func save(_ data: Data, for key: String, scope: String) -> Bool
    func load(for key: String, scope: String) -> CachedResponse?
    func remove(for key: String, scope: String)
    func keepOnly(scope: String)
    func removeAll()
}

/// The default where nothing should be kept, for example a one-shot intent or a unit test.
struct NoResponseCache: ResponseCache {
    @discardableResult
    func save(_ data: Data, for key: String, scope: String) -> Bool { false }
    func load(for key: String, scope: String) -> CachedResponse? { nil }
    func remove(for key: String, scope: String) {}
    func keepOnly(scope: String) {}
    func removeAll() {}
}

/// The last successful response of each read route, on disk, so a launch without a network still
/// shows what the user saw before (issue #203). It is not a mirror of the data: only a successful
/// `GET` is written, a failed one falls back to it, and the next live answer replaces it.
///
/// The files live in the app's own Application Support folder: one folder per user scope, protected
/// by the iOS data protection of the sandbox, excluded from backups, and deleted on sign-out. The
/// keychain is only for the token; this data is regenerable.
struct OfflineCache: ResponseCache {
    let directory: URL

    init(directory: URL = OfflineCache.defaultDirectory) {
        self.directory = directory
    }

    static var defaultDirectory: URL {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? FileManager.default.temporaryDirectory
        return base.appending(path: "OfflineCache", directoryHint: .isDirectory)
    }

    /// The folder for one user. `Profile` carries no user id, and a bearer token belongs to exactly
    /// one user, so its SHA-256 names the folder; the token itself never reaches the disk.
    static func scope(for token: String) -> String {
        digest(token)
    }

    static func fileName(for key: String) -> String {
        digest(key) + ".json"
    }

    private static func digest(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    func url(for key: String, scope: String) -> URL {
        directory
            .appending(path: scope, directoryHint: .isDirectory)
            .appending(path: Self.fileName(for: key))
    }

    /// Writes the body atomically with the given date. A full disk or a sandbox error just means no
    /// cache for this response; the caller already has the live value.
    @discardableResult
    func save(_ data: Data, for key: String, scope: String) -> Bool {
        save(data, for: key, scope: scope, at: Date())
    }

    @discardableResult
    func save(_ data: Data, for key: String, scope: String, at date: Date) -> Bool {
        let file = url(for: key, scope: scope)
        do {
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            try FileManager.default.setAttributes([.modificationDate: date], ofItemAtPath: file.path(percentEncoded: false))
            excludeFromBackup(file.deletingLastPathComponent())
            return true
        } catch {
            return false
        }
    }

    func load(for key: String, scope: String) -> CachedResponse? {
        let file = url(for: key, scope: scope)
        guard let data = try? Data(contentsOf: file) else { return nil }
        let savedAt = (try? file.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? .distantPast
        return CachedResponse(data: data, savedAt: savedAt)
    }

    /// Drops one entry, for example after its bytes no longer decode against the current model.
    func remove(for key: String, scope: String) {
        try? FileManager.default.removeItem(at: url(for: key, scope: scope))
    }

    func remove(scope: String) {
        try? FileManager.default.removeItem(at: directory.appending(path: scope, directoryHint: .isDirectory))
    }

    /// After a sign-in: another account's cached data must not stay around.
    func keepOnly(scope: String) {
        let children = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
        for child in children where child.lastPathComponent != scope {
            try? FileManager.default.removeItem(at: child)
        }
    }

    /// Sign-out and account deletion: nothing cached survives.
    func removeAll() {
        try? FileManager.default.removeItem(at: directory)
    }

    private func excludeFromBackup(_ url: URL) {
        var url = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }
}
