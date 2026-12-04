import AVFoundation
import CryptoKit
import Foundation
import Testing
import UIKit
@testable import Makarra

private let validToken = "ft_" + String(repeating: "a", count: 43)

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Answers by path; records which paths were asked.
private final class GoldTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var asked: [String] = []
    private let entitlement: String
    private let pack: (status: Int, body: String)

    init(entitlement: String, pack: (Int, String)) {
        self.entitlement = entitlement
        self.pack = pack
    }

    var paths: [String] { lock.withLock { asked } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let url = request.url ?? URL(filePath: "/")
        lock.withLock { asked.append(url.path()) }
        let reply = url.path().hasSuffix("/gold") ? pack : (200, entitlement)
        let response = HTTPURLResponse(url: url, statusCode: reply.0, httpVersion: nil, headerFields: nil)
        return (Data(reply.1.utf8), response ?? URLResponse())
    }
}

private final class Registrations: @unchecked Sendable {
    private let lock = NSLock()
    private var names: [String] = []
    var registered: [String] { lock.withLock { names } }
    func add(_ name: String) { lock.withLock { names.append(name) } }
}

private let now = Date(timeIntervalSince1970: 1_796_000_000)

private func signedProof(_ key: P256.Signing.PrivateKey, tier: String, exp: Date) throws -> String {
    let raw = key.publicKey.rawRepresentation
    let kid = EntitlementKey(x: Base64URL.encode(raw.prefix(32)), y: Base64URL.encode(raw.suffix(32))).kid
    let header = Base64URL.encode(Data(#"{"alg":"ES256","kid":"\#(kid)"}"#.utf8))
    let claims = Base64URL.encode(Data(#"{"iss":"https://billing.stammkneipe.dev","sub":"ory-henry","aud":"makarra","tier":"\#(tier)","iat":0,"exp":\#(Int(exp.timeIntervalSince1970))}"#.utf8))
    let signature = try key.signature(for: Data((header + "." + claims).utf8))
    return header + "." + claims + "." + Base64URL.encode(signature.rawRepresentation)
}

private let packJSON = #"{"version":1,"font":{"postscript_name":"MakarraGold-Regular","license":"OFL-1.1","data":"AAEAAA=="}}"#

@MainActor
struct GoldStoreTests {
    let signing = P256.Signing.PrivateKey()
    let directory = URL.temporaryDirectory.appending(path: "GoldPackTests-\(UUID().uuidString)", directoryHint: .isDirectory)
    private let registrations = Registrations()

    private var key: EntitlementKey {
        let raw = signing.publicKey.rawRepresentation
        return EntitlementKey(x: Base64URL.encode(raw.prefix(32)), y: Base64URL.encode(raw.suffix(32)))
    }

    private var cache: GoldPackCache {
        let registrations = registrations
        return GoldPackCache(directory: directory, register: { url in
            registrations.add(url.lastPathComponent)
            return "MakarraGold-Regular"
        }, unregister: { _ in })
    }

    private func setUp(tier: String, exp: Date = now.addingTimeInterval(86_400), pack: (Int, String) = (200, packJSON)) throws -> (EntitlementStore, LoginState, GoldTransport) {
        let proof = try signedProof(signing, tier: tier, exp: exp)
        let transport = GoldTransport(entitlement: #"{"tier":"\#(tier)","proof":"\#(proof)","ory_id":"ory-henry"}"#, pack: pack)
        let app = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        return (EntitlementStore(verifier: ProofVerifier(keys: [key]), cache: cache), app, transport)
    }

    @Test func plusUnlocksAndLoadsThePackIntoCaches() async throws {
        let (store, app, transport) = try setUp(tier: "plus")
        await store.refresh(using: app, now: now)
        #expect(store.access == .unlocked(expiresAt: now.addingTimeInterval(86_400), fontName: "MakarraGold-Regular"))
        #expect(transport.paths == ["/api/entitlement", "/api/entitlement/assets/gold"])
        #expect(registrations.registered == ["gold-font.ttf"])
        #expect(!cache.isEmpty)
        store.reset()
    }

    @Test func freeStaysLockedAndNeverAsksForThePack() async throws {
        let (store, app, transport) = try setUp(tier: "none")
        await store.refresh(using: app, now: now)
        #expect(store.access == .locked)
        #expect(transport.paths == ["/api/entitlement"])
        #expect(cache.isEmpty)
    }

    @Test func expiryLocksAndDeletesThePack() async throws {
        let (store, app, _) = try setUp(tier: "vip", exp: now.addingTimeInterval(60))
        await store.refresh(using: app, now: now)
        #expect(store.isUnlocked(now: now))
        #expect(!cache.isEmpty)
        #expect(!store.isUnlocked(now: now.addingTimeInterval(61)))
        #expect(store.access == .locked)
        #expect(cache.isEmpty)
    }

    @Test func aStaleCachedPackIsDeletedInsteadOfUsed() throws {
        let pack = try MakarraJSON.decode(GoldPack.self, from: Data(packJSON.utf8))
        #expect(cache.store(pack, expiresAt: now.addingTimeInterval(10)) == "MakarraGold-Regular")
        #expect(cache.cachedFont(now: now) == "MakarraGold-Regular")
        #expect(cache.cachedFont(now: now.addingTimeInterval(10)) == nil)
        #expect(cache.isEmpty)
    }

    @Test func aMissingPackFallsBackToTheSerif() async throws {
        let (store, app, _) = try setUp(tier: "premium", pack: (404, #"{"error":{"code":"not_found","message":"No such asset pack."}}"#))
        await store.refresh(using: app, now: now)
        #expect(store.access == .unlocked(expiresAt: now.addingTimeInterval(86_400), fontName: nil))
    }

    @Test func signOutForgetsTheUnlock() async throws {
        let (store, app, _) = try setUp(tier: "plus")
        await store.refresh(using: app, now: now)
        store.reset()
        #expect(store.access == .unknown)
        #expect(cache.isEmpty)
    }
}

private func goldStats() throws -> WorkoutShareStats {
    guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(goldWorkoutJSON.utf8)) else {
        throw CocoaError(.coderReadCorrupt)
    }
    return WorkoutShareStats(workout: workout, durationSeconds: 2_880)
}

@MainActor
struct GoldExportTests {
    @Test func goldFontFallsBackToHelveticaNeueWithoutAPack() {
        #expect(GoldFont(pack: nil) == .helveticaNeue)
        #expect(GoldFont(pack: "InterTight-Regular_Thin") == .pack("InterTight-Regular_Thin"))
        #expect(GoldType.uiFont(.helveticaNeue, size: 20, weight: .light).fontName == "HelveticaNeue-Light")
        #expect(GoldType.uiFont(.helveticaNeue, size: 20, weight: .medium).fontName == "HelveticaNeue-Medium")
    }

    /// The pack is one variable font; Light and Medium are points on its `wght` axis.
    @Test(arguments: [(GoldType.Weight.light, 300.0), (.medium, 500.0)])
    func packFontAsksForTheWeightOnItsAxis(weight: GoldType.Weight, value: Double) {
        let descriptor = GoldType.packDescriptor("InterTight-Regular_Thin", weight: weight)
        let variation = UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String)
        let axes = descriptor.fontAttributes[variation] as? [Int: Double]
        #expect(axes?[GoldType.weightAxis] == value)
    }

    @Test func goldStillRendersAtStorySize() throws {
        let image = try #require(ShareExport.render(background: .dark, stats: try goldStats(), options: ShareOptions(style: .gold)))
        #expect(image.size == ShareFormat.story.size)
    }

    @Test func sheenSweepsAndRests() {
        #expect(GoldSheen.phase(at: 0) == 0)
        #expect(GoldSheen.phase(at: 1.6) == 0.5)
        #expect(GoldSheen.phase(at: 3.5) == nil)
        #expect(GoldSheen.phase(at: 4) == 0)
    }

    @Test func videoIsEightSecondsOfStoryH264() async throws {
        let video = try await GoldVideo.export(background: .dark, stats: try goldStats(), options: ShareOptions(style: .gold, format: .feed), goldFont: nil)
        defer { try? FileManager.default.removeItem(at: video.url) }
        let asset = AVURLAsset(url: video.url)
        let duration = try await asset.load(.duration)
        #expect(abs(duration.seconds - 8) < 0.1)
        let track = try #require(try await asset.loadTracks(withMediaType: .video).first)
        #expect(try await track.load(.naturalSize) == CGSize(width: 1080, height: 1920))
        let formats = try await track.load(.formatDescriptions)
        #expect(formats.first.map(CMFormatDescriptionGetMediaSubType) == kCMVideoCodecType_H264)
    }
}

private let goldWorkoutJSON = """
{"id":"w-gold","client_request_id":null,"performed_on":"2026-12-04","type":"strength","notes":null,"exercises":[],
"created_at":"2026-12-04T18:00:00.000Z","updated_at":"2026-12-04T18:00:00.000Z"}
"""
