import SwiftUI

/// Einstellungen → Erinnerung. Turning it on asks for notification permission; a denial turns the
/// switch back off and says where to change it.
struct ReminderSection: View {
    let app: LoginState
    @AppStorage(ReminderPreference.key) private var enabled = false
    @State private var denied = false

    var body: some View {
        Section {
            Toggle("Sonntag 18 Uhr erinnern", isOn: $enabled)
                .typeRole(.body)
                .onChange(of: enabled) { _, isOn in
                    Task { await apply(isOn) }
                }
        } header: {
            Text("Erinnerung")
        } footer: {
            Text(denied
                ? "Mitteilungen sind aus. Erlaube sie in den iOS-Einstellungen unter Makarra."
                : "Nur wenn das Kraft-Ziel der Woche noch offen ist.")
                .typeRole(.caption)
                .foregroundStyle(denied ? Color.danger : Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
    }

    private func apply(_ isOn: Bool) async {
        if isOn, !(await SystemWeeklyReminder().requestPermission()) {
            denied = true
            enabled = false
            return
        }
        denied = false
        await WidgetSync(app: app).refresh()
    }
}
