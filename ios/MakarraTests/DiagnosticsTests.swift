import Foundation
import Testing
@testable import Makarra

/// "Über & Diagnose": the copied summary names versions, host and counts, and nothing else —
/// in particular never a token value, an email or a user id.
@Suite("Diagnostics snapshot")
struct DiagnosticsTests {
    private var labels: DiagnosticsLabels {
        DiagnosticsLabels(
            title: "About", app: "App", watchApp: "Watch app", watchConnected: "Watch connected",
            server: "Server", lastSync: "Last sync", pending: "Pending", parked: "Parked",
            signIn: "Sign-in", os: "iOS", device: "Device", copy: "Copy", copied: "Copied",
            unknown: "Unknown", unavailable: "Unavailable", never: "Never", connected: "Connected",
            notReachable: "Not reachable", appSession: "App session", apiKey: "API key",
            footer: "No secrets."
        )
    }

    private func snapshot(signInKind: SignInKind = .appSession) -> DiagnosticsSnapshot {
        DiagnosticsSnapshot(
            appVersion: "1.2.0",
            appBuild: "42",
            watchVersion: "1.1.0",
            watchSupported: true,
            watchReachable: true,
            serverHost: "makarra.stammkneipe.dev",
            lastSuccessfulSync: Date(timeIntervalSince1970: 1_700_000_000),
            pendingOutboxCount: nil,
            parkedOutboxCount: nil,
            signInKind: signInKind,
            osVersion: "26.1",
            deviceModel: "iPhone17,2"
        )
    }

    @Test func summaryNamesVersionsHostAndSync() {
        let text = snapshot().summary(labels: labels)
        #expect(text.contains("About"))
        #expect(text.contains("App: 1.2.0 (42)"))
        #expect(text.contains("Watch app: 1.1.0"))
        #expect(text.contains("Watch connected: Connected"))
        #expect(text.contains("Server: makarra.stammkneipe.dev"))
        #expect(text.contains("Pending: Unavailable"))
        #expect(text.contains("Parked: Unavailable"))
        #expect(text.contains("Sign-in: App session"))
        #expect(text.contains("iOS: 26.1"))
        #expect(text.contains("Device: iPhone17,2"))
        #expect(text.contains("2023"))
    }

    @Test func summaryWithoutWatchOrSyncSaysSo() {
        var snap = snapshot()
        snap.watchVersion = nil
        snap.watchSupported = false
        snap.watchReachable = false
        snap.lastSuccessfulSync = nil
        let text = snap.summary(labels: labels)
        #expect(text.contains("Watch app: Unavailable"))
        #expect(text.contains("Watch connected: Unavailable"))
        #expect(text.contains("Last sync: Never"))
    }

    @Test func countsRenderWhenPresent() {
        var snap = snapshot()
        snap.pendingOutboxCount = 3
        snap.parkedOutboxCount = 1
        let text = snap.summary(labels: labels)
        #expect(text.contains("Pending: 3"))
        #expect(text.contains("Parked: 1"))
    }

    @Test func summaryNeverContainsASecret() throws {
        let ft = try #require(APIToken("ft_" + String(repeating: "s", count: 43)))
        let stk = try #require(APIToken("stk_v1_" + String(repeating: "s", count: 32)))
        for kind in [SignInKind.appSession, .apiKey] {
            let text = snapshot(signInKind: kind).summary(labels: labels)
            #expect(!text.contains(ft.value))
            #expect(!text.contains(stk.value))
            #expect(!text.contains("ft_"))
            #expect(!text.contains("stk_v1_"))
            #expect(!text.contains("@"))
        }
        #expect(SignInKind.from(ft) == .appSession)
        #expect(SignInKind.from(stk) == .apiKey)
        #expect(SignInKind.from(nil) == .unknown)
        #expect(snapshot(signInKind: .apiKey).summary(labels: labels).contains("API key"))
    }

    /// The pre-`appVersion` shape of a watch command, as an older watch sends it.
    private struct LegacyWatchCommand: Codable {
        let id: UUID
        let action: WatchCommand.Action
        let sentAt: Date?
        private enum CodingKeys: String, CodingKey { case id, action, sentAt }
    }

    @Test func watchCommandDecodesAcrossVersions() throws {
        let id = UUID()
        let sentAt = Date(timeIntervalSince1970: 1_700_000_000)
        let legacy = LegacyWatchCommand(id: id, action: .skipRest, sentAt: sentAt)
        let oldBytes = try #require(WatchWire.encode([legacy]))
        let decodedOld = try #require(WatchWire.commands(from: oldBytes))
        #expect(decodedOld.first?.appVersion == nil)
        #expect(decodedOld.first?.id == id)

        let current = WatchCommand(id: id, action: .skipRest, sentAt: sentAt, appVersion: "1.1.0")
        let newBytes = try #require(WatchWire.encode([current]))
        let decodedLegacy = try JSONDecoder().decode([LegacyWatchCommand].self, from: newBytes)
        #expect(decodedLegacy.first?.id == id)
        #expect(decodedLegacy.first?.action == .skipRest)
    }

    @Test func serverHostIsHostOnly() {
        #expect(APIServer.production.diagnosticsHost == "makarra.stammkneipe.dev")
        #expect(!APIServer.production.diagnosticsHost.contains("/"))
        #expect(!APIServer.production.diagnosticsHost.contains(":"))
    }
}
