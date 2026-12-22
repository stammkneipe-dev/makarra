import SwiftUI

/// Publishes one finished workout to Strava: a preview of exactly what will be sent, the
/// confirmed start and duration, the visibility, and then the one fixed result.
struct StravaExportView: View {
    let workout: Workout
    let app: LoginState
    @Environment(\.dismiss) private var dismiss
    @State private var draft: StravaExportDraft
    @State private var preview: StravaPreview?
    @State private var record: StravaExportRecord?
    @State private var busy = false
    @State private var error: APIError?
    @FocusState private var durationFocused: Bool

    init(workout: Workout, app: LoginState) {
        self.workout = workout
        self.app = app
        let start = StravaExportDraft.defaultStart(on: workout.performedOn) ?? Date()
        _draft = State(
            initialValue: StravaExportDraft(
                performedOn: workout.performedOn,
                start: start,
                elapsedMinutes: Self.defaultMinutes(workout)
            )
        )
    }

    private static func defaultMinutes(_ workout: Workout) -> String {
        switch workout {
        case .strength: ""
        case .bike(let ride): String(ride.durationMin)
        case .swim(let swim): String(swim.durationMin)
        }
    }

    /// The performed day only: the server refuses a start on any other day.
    private var dayRange: ClosedRange<Date> {
        let calendar = Calendar.current
        let start = calendar.startOfDay(for: draft.start)
        let end = calendar.date(byAdding: .second, value: 86_399, to: start) ?? start
        return start...end
    }

    /// The device zone by name; the picker and the request use the same zone.
    private var timeZoneText: String { TimeZone.current.identifier }

    var body: some View {
        NavigationStack {
            List {
                if let record {
                    resultSection(record)
                } else {
                    startSection
                    durationSection
                    visibilitySection
                    actionSection
                }
                if let error {
                    Section {
                        Text(error.userMessage)
                            .typeRole(.caption)
                            .foregroundStyle(Color.red)
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Zu Strava")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") { dismiss() }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Fertig") { durationFocused = false }
                }
            }
            .task { await loadRecord() }
        }
        .tint(Color.kraftInk)
        .accessibilityIdentifier("strava.export")
    }

    private var startSection: some View {
        Section {
            DatePicker(
                "Startzeit",
                selection: $draft.start,
                in: dayRange,
                displayedComponents: [.date, .hourAndMinute]
            )
            LabeledContent("Zeitzone", value: timeZoneText)
        } header: {
            Text("Start")
        } footer: {
            Text("Bitte die tatsächliche Startzeit prüfen; sie wird nicht aus anderen Feldern abgeleitet.")
                .typeRole(.caption)
        }
        .listRowBackground(Color.surface)
    }

    private var durationSection: some View {
        Section {
            TextField("Minuten", text: $draft.elapsedMinutes)
                .keyboardType(.numberPad)
                .focused($durationFocused)
        } header: {
            Text("Dauer")
        } footer: {
            Text("Verstrichene Gesamtzeit in Minuten, einschließlich Pausen.")
                .typeRole(.caption)
        }
        .listRowBackground(Color.surface)
    }

    private var visibilitySection: some View {
        Section {
            Picker("Sichtbarkeit", selection: $draft.visibility) {
                Text("Strava-Standard").tag(StravaVisibility.accountDefault)
                Text("Nur Follower").tag(StravaVisibility.followersOnly)
                Text("Nur ich").tag(StravaVisibility.onlyMe)
            }
            if draft.visibility == .accountDefault {
                Text("Kann je nach deinem Strava-Konto öffentlich sein.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
        } header: {
            Text("Sichtbarkeit")
        }
        .listRowBackground(Color.surface)
    }

    private var actionSection: some View {
        Section {
            if let preview { previewBlock(preview) }
            if preview?.status == .ready {
                Button {
                    Task { await sendNow() }
                } label: {
                    Label("Jetzt senden", systemImage: "paperplane")
                }
                .buttonStyle(.borderedProminent)
                .disabled(busy)
                .accessibilityIdentifier("strava.export.send")
            } else {
                Button {
                    Task { await previewNow() }
                } label: {
                    Label("Vorschau", systemImage: "eye")
                }
                .disabled(busy)
                .accessibilityIdentifier("strava.export.preview")
            }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private func previewBlock(_ preview: StravaPreview) -> some View {
        switch preview.status {
        case .ready:
            if let summary = preview.summary {
                LabeledContent("Sportart", value: summary.sport)
                LabeledContent("Titel", value: summary.title)
                LabeledContent("Start", value: formattedStart(summary.start.local))
                LabeledContent("Dauer", value: "\(summary.elapsedS / 60) Min.")
            }
        case .incomplete:
            Text("Noch ergänzen: " + (preview.missing ?? []).joined(separator: ", "))
        case .invalid:
            ForEach(preview.issues ?? [], id: \.problem) { issue in
                Text(issueText(issue))
            }
        }
    }

    /// The wire value is a wall clock without a zone; show it in the device locale and zone.
    private func formattedStart(_ local: String) -> String {
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.timeZone = .current
        parser.dateFormat = "yyyy-MM-dd'T'HH:mm"

        guard let date = parser.date(from: local) else { return local }

        let display = DateFormatter()
        display.locale = .current
        display.timeZone = .current
        display.dateStyle = .medium
        display.timeStyle = .short

        return display.string(from: date)
    }

    private func issueText(_ issue: StravaPreview.Issue) -> String {
        switch issue.problem {
        case "planned_only": String(localized: "Nur eine geplante Einheit, kein Training.")
        case "missing_offset": String(localized: "Der UTC-Versatz fehlt.")
        case "not_performed_on": String(localized: "Der Start liegt nicht am Trainingstag.")
        case "not_positive": String(localized: "Die Dauer muss größer als null sein.")
        default: issue.field + ": " + issue.problem
        }
    }

    @ViewBuilder
    private func resultSection(_ record: StravaExportRecord) -> some View {
        Section {
            switch record.status {
            case .sent:
                Label("Gesendet", systemImage: "checkmark.circle")
            case .pending:
                Text("Sendung läuft oder wurde unterbrochen. Bitte in Strava prüfen.")
            case .unknown:
                Text("Ergebnis unklar. Bitte in Strava prüfen, nicht erneut senden.")
            case .failed:
                Text("Von Strava abgelehnt. Keine erneute Sendung.")
            }
        } header: {
            Text("Ergebnis")
        }
        .listRowBackground(Color.surface)
    }

    private func loadRecord() async {
        do {
            record = try await app.send(
                Endpoint<StravaExportResponse>.stravaExportRecord(sessionID: workout.id)
            ).record
        } catch {
            record = nil
        }
    }

    private func previewNow() async {
        busy = true
        defer { busy = false }
        do {
            let endpoint = try Endpoint<StravaPreviewResponse>.stravaPreview(
                draft.previewRequest(sessionID: workout.id)
            )
            preview = try await app.send(endpoint).preview
            error = nil
        } catch let failure as APIError {
            self.error = failure
        } catch {
            self.error = nil
        }
    }

    private func sendNow() async {
        busy = true
        defer { busy = false }
        do {
            let endpoint = try Endpoint<StravaExportResponse>.stravaExport(
                draft.exportRequest(sessionID: workout.id)
            )
            record = try await app.send(endpoint).record
            error = nil
        } catch let failure as APIError {
            self.error = failure
            await loadRecord()
        } catch {
            self.error = nil
        }
    }
}
