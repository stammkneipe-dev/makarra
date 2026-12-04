import CoreText
import Foundation

/// The Gold pack on disk (ADR-018): the font file and its expiry in the Caches folder, never in the
/// app bundle or in backups. The expiry is the proof's `exp`; a stale pack is deleted, not used. The
/// folder unlocks nothing by itself: the overlay needs a verified proof in memory as well.
struct GoldPackCache: Sendable {
    /// Registers a font file for this process and returns its PostScript name; nil if it is no font.
    typealias Registrar = @Sendable (URL) -> String?
    typealias Unregistrar = @Sendable (URL) -> Void

    let directory: URL
    let register: Registrar
    let unregister: Unregistrar

    private struct Manifest: Codable {
        let version: Int
        let fileName: String
        let expiresAt: Date
    }

    init(
        directory: URL = URL.cachesDirectory.appending(path: "GoldPack", directoryHint: .isDirectory),
        register: @escaping Registrar = GoldPackCache.registerWithCoreText,
        unregister: @escaping Unregistrar = GoldPackCache.unregisterWithCoreText
    ) {
        self.directory = directory
        self.register = register
        self.unregister = unregister
    }

    private var manifestURL: URL { directory.appending(path: "manifest.json") }

    /// The registered PostScript name of a cached pack that is still valid at `now`. A stale or
    /// unreadable pack is deleted.
    func cachedFont(now: Date) -> String? {
        guard let data = try? Data(contentsOf: manifestURL),
              let manifest = try? JSONDecoder().decode(Manifest.self, from: data)
        else {
            purge()
            return nil
        }
        guard manifest.expiresAt > now else {
            purge()
            return nil
        }
        return register(directory.appending(path: manifest.fileName))
    }

    /// Writes the pack and registers its font; nil when the data is no font the system can load.
    func store(_ pack: GoldPack, expiresAt: Date) -> String? {
        purge()
        let fileName = "gold-font." + Self.fileExtension(pack.font.data)
        let manifest = Manifest(version: pack.version, fileName: fileName, expiresAt: expiresAt)
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try pack.font.data.write(to: directory.appending(path: fileName), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            try JSONEncoder().encode(manifest).write(to: manifestURL, options: .atomic)
        } catch {
            purge()
            return nil
        }
        return register(directory.appending(path: fileName))
    }

    /// Unregisters the font and deletes the folder.
    func purge() {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
        for file in files where file.lastPathComponent.hasPrefix("gold-font.") {
            unregister(file)
        }
        try? FileManager.default.removeItem(at: directory)
    }

    var isEmpty: Bool { !FileManager.default.fileExists(atPath: directory.path(percentEncoded: false)) }

    /// OpenType with CFF outlines starts with `OTTO`; everything else is treated as TrueType.
    private static func fileExtension(_ data: Data) -> String {
        data.prefix(4) == Data("OTTO".utf8) ? "otf" : "ttf"
    }

    static let registerWithCoreText: Registrar = { url in
        guard let descriptors = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor],
              let first = descriptors.first,
              let name = CTFontDescriptorCopyAttribute(first, kCTFontNameAttribute) as? String
        else { return nil }
        var error: Unmanaged<CFError>?
        if !CTFontManagerRegisterFontsForURL(url as CFURL, .process, &error) {
            // Already registered by an earlier load in this process: the name is still usable.
            let code = error.map { CFErrorGetCode($0.takeRetainedValue()) }
            guard code == CTFontManagerError.alreadyRegistered.rawValue else { return nil }
        }
        return name
    }

    static let unregisterWithCoreText: Unregistrar = { url in
        CTFontManagerUnregisterFontsForURL(url as CFURL, .process, nil)
    }
}
