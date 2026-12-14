import SwiftUI
import UIKit

/// Einstellungen → "Über & Diagnose": installed versions and sync state, read-only, with a copy
/// button whose plain-text summary is safe to forward to support (no token, email or user id).
struct DiagnosticsSection: View {
    let app: LoginState
    @State private var copied = false

    var body: some View {
        let snapshot = DiagnosticsBuilder.make(app: app)
        let labels = DiagnosticsLabels.localized
        Section {
            row(labels.app, snapshot.appText)
            row(labels.watchApp, snapshot.watchVersionText(labels))
            row(labels.watchConnected, snapshot.watchConnectedText(labels))
            row(labels.server, snapshot.serverHost)
            row(labels.lastSync, snapshot.lastSyncText(labels))
            row(labels.pending, snapshot.pendingText(labels))
            row(labels.parked, snapshot.parkedText(labels))
            row(labels.signIn, snapshot.signInText(labels))
            row(labels.os, snapshot.osVersion)
            row(labels.device, snapshot.deviceModel)
            Button {
                UIPasteboard.general.string = snapshot.summary(labels: labels)
                copied = true
            } label: {
                Label(copied ? labels.copied : labels.copy, systemImage: copied ? "checkmark" : "doc.on.doc")
            }
            .typeRole(.body)
            .accessibilityIdentifier("settings.diagnostics.copy")
        } header: {
            Text(labels.title)
        } footer: {
            Text(labels.footer)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
        .task(id: copied) {
            guard copied else { return }
            try? await Task.sleep(for: .seconds(2))
            copied = false
        }
    }

    private func row(_ label: String, _ value: String) -> some View {
        LabeledContent(label) {
            Text(value)
                .multilineTextAlignment(.trailing)
        }
        .typeRole(.body)
    }
}
