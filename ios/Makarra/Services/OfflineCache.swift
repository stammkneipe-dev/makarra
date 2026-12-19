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
    /// Drops every cached read whose key starts with `prefix`, for example all session pages after
    /// a confirmed write (#44).
    func remove(matching prefix: String, scope: String)
    func keepOnly(scope: String)
    func removeAll()
}

/// The default where nothing should be kept, for example a one-shot intent or a unit test.
struct NoResponseCache: ResponseCache {
    @discardableResult
    func save(_ data: Data, for key: String, scope: String) -> Bool { false }
    func load(for key: String, scope: String) -> CachedResponse? { nil }
    func remove(for key: String, scope: String) {}
    func remove(matching prefix: String, scope: String) {}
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

    /// The key travels encoded in the file name, so `remove(matching:)` can find a resource's
    /// entries without a separate index.
    static func fileName(for key: String) -> String {
        Data(key.utf8).base64EncodedString()
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "=", with: "") + ".json"
    }

    private static func key(fromFileName name: String) -> String? {
        guard name.hasSuffix(".json") else { return nil }
        var encoded = String(name.dropLast(5))
            .replacingOccurrences(of: "_", with: "/")
            .replacingOccurrences(of: "-", with: "+")
        let padding = encoded.count % 4
        if padding > 0 { encoded += String(repeating: "=", count: 4 - padding) }
        guard let data = Data(base64Encoded: encoded) else { return nil }
        return String(data: data, encoding: .utf8)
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

    func remove(matching prefix: String, scope: String) {
        let folder = directory.appending(path: scope, directoryHint: .isDirectory)
        let files = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        for file in files {
            guard let key = Self.key(fromFileName: file.lastPathComponent), key.hasPrefix(prefix) else { continue }
            try? FileManager.default.removeItem(at: file)
        }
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
