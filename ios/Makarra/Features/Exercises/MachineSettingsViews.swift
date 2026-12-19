import SwiftUI

/// "Sitz 4 · Polster 2" under the exercise name in the live workout (#94). Shows nothing until a
/// setting is stored; a tap opens the editor.
struct MachineSettingsLine: View {
    let app: LoginState
    let exerciseID: String
    let name: String
    @State private var editing = false

    var body: some View {
        let settings = app.machineSettings.settings(for: exerciseID)
        // A VStack, not a Group: modifiers on an empty Group are dropped, and the task would never load.
        VStack(alignment: .leading, spacing: 0) {
            if let line = MachineSettingsText.line(settings) {
                Button { editing = true } label: {
                    Text(line)
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkTertiary)
                        .multilineTextAlignment(.leading)
                        .textCase(nil)
                }
                .padding(.top, Theme.Space.unit)
                .buttonStyle(.borderless)
                .accessibilityLabel(MachineSettingsText.spoken(settings))
                .accessibilityHint("Bearbeiten")
            }
        }
        .task(id: exerciseID) { await app.machineSettings.load(exerciseID: exerciseID, using: app) }
        .sheet(isPresented: $editing) {
            MachineSettingsEditor(app: app, exerciseID: exerciseID, name: name)
        }
    }
}

/// The settings in the exercise detail: the stored list, or a button to start one.
struct MachineSettingsSection: View {
    let app: LoginState
    let exerciseID: String
    let name: String
    @State private var editing = false

    var body: some View {
        let settings = app.machineSettings.settings(for: exerciseID)
        let state = app.machineSettings.state(for: exerciseID)
        Section("Einstellungen") {
            if case .failed(let error) = state {
                Text(error.userMessage)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                Button("Erneut") { Task { await app.machineSettings.load(exerciseID: exerciseID, using: app, retry: true) } }
            } else {
                ForEach(settings, id: \.label) { setting in
                    LabeledContent(setting.label, value: setting.value)
                        .typeRole(.body)
                }
                if case .loading = state {
                    ProgressView()
                } else if app.machineSettings.isLoaded(exerciseID) {
                    Button(settings.isEmpty ? "Einstellungen merken" : "Einstellungen ändern", systemImage: "slider.horizontal.3") {
                        editing = true
                    }
                }
            }
        }
        .listRowBackground(Color.surface)
        .task(id: exerciseID) { await app.machineSettings.load(exerciseID: exerciseID, using: app) }
        .sheet(isPresented: $editing) {
            MachineSettingsEditor(app: app, exerciseID: exerciseID, name: name)
        }
    }
}
