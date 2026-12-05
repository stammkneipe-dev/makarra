import SwiftUI

/// Einstellungen from docs/ios/plan.md: access status, Profil, API-Token, Konto.
struct SettingsView: View {
    @State private var settings: SettingsModel
    @State private var appIcon = AppIconModel(switcher: UIApplication.shared)
    @State private var draft: ProfileDraft?
    @State private var confirmingDelete = false
    @State private var deleteEmail = ""
    @State private var redeemingCode = false
    @Environment(\.openURL) private var openURL
    @AppStorage(RestPreference.key) private var restSeconds = RestPreference.defaultSeconds
    @AppStorage(RestCuePreference.gongKey) private var restGong = RestCuePreference.defaultOn
    @AppStorage(RestCuePreference.hapticKey) private var restHaptic = RestCuePreference.defaultOn
    @AppStorage(WarmupPreference.key) private var suggestWarmups = WarmupPreference.defaultOn

    private let server: APIServer
    private let health: HealthSync
    private let app: LoginState

    init(app: LoginState) {
        _settings = State(initialValue: SettingsModel(app: app))
        server = app.server
        health = HealthSync(app: app)
        self.app = app
    }

    var body: some View {
        NavigationStack {
            content
                .scrollContentBackground(.hidden)
                .background(Color.paper)
                .navigationTitle(AppTab.einstellungen.title)
                .task { await settings.load() }
                .refreshable { await settings.load() }
                .onChange(of: settings.account?.profile) { _, profile in
                    if let profile { draft = ProfileDraft(profile) }
                }
                .alert("Fehler", item: $settings.actionError) { _ in
                    Button("OK", role: .cancel) {}
                } message: { error in
                    Text(error.userMessage)
                }
                .sheet(isPresented: $redeemingCode) { CodeRedeemSheet(app: app) }
                .alert("Konto löschen", isPresented: $confirmingDelete) {
                    TextField("E-Mail", text: $deleteEmail)
                        .textContentType(.emailAddress)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    Button("Endgültig löschen", role: .destructive) {
                        Task { await settings.deleteAccount(email: deleteEmail) }
                    }
                    Button("Abbrechen", role: .cancel) {}
                } message: {
                    Text(AccountDeletionText.confirmation)
                }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch settings.phase {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .failed(let error):
            ContentUnavailableView {
                Label("Nicht geladen", systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button("Erneut") { Task { await settings.load() } }
                    .buttonStyle(.glass)
            }
        case .loaded(let account):
            List {
                Section {
                    Text("Angemeldet als \(account.profile.displayName) (\(account.email))")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                        .listRowBackground(Color.surface)
                }
                profileSection
                trainingSection
                ReminderSection(app: app)
                AppIconSection(model: appIcon)
                HealthSettingsSection(health: health)
                tokenSection(account.tokens)
                accountSection
                Section {
                    Text(AppName.current)
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                        .frame(maxWidth: .infinity)
                        .listRowBackground(Color.clear)
                }
            }
        }
    }

    @ViewBuilder
    private var profileSection: some View {
        if let binding = Binding($draft) {
            Section("Profil") {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    TextField("Anzeigename", text: binding.displayName)
                        .typeRole(.body)
                        .textContentType(.nickname)
                    issue("display_name")
                }
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    LabeledContent("Größe (cm)") {
                        TextField("leer", text: binding.heightText)
                            .keyboardType(.numberPad)
                            .multilineTextAlignment(.trailing)
                    }
                    .typeRole(.body)
                    issue("height_cm")
                }
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Stepper(value: binding.weeklyStrengthTarget, in: ProfileDraft.targetRange) {
                        LabeledContent("Kraft-Ziel pro Woche") {
                            Text(binding.wrappedValue.weeklyStrengthTarget, format: .number)
                                .typeRole(.metric)
                                .contentTransition(.numericText())
                        }
                    }
                    .typeRole(.body)
                    issue("weekly_strength_target")
                }
                Button {
                    let current = binding.wrappedValue
                    Task { await settings.saveProfile(current) }
                } label: {
                    Label(settings.profileSaved ? "Gespeichert" : "Speichern", systemImage: settings.profileSaved ? "checkmark" : "square.and.arrow.down")
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    private func tokenSection(_ tokens: [ApiTokenInfo]) -> some View {
        Section {
            ForEach(tokens) { token in
                TokenRow(token: token)
                    .swipeActions(edge: .trailing) {
                        if !token.isRevoked {
                            Button(role: .destructive) {
                                Task { await settings.revoke(token) }
                            } label: {
                                Label("Widerrufen", systemImage: "xmark.circle")
                            }
                        }
                    }
            }
            Button {
                if let url = server.pageURL(.dashboard) { openURL(url) }
            } label: {
                Label("Neuen Token im Browser anlegen", systemImage: "safari")
            }
        } header: {
            Text("API-Token")
        } footer: {
            Text("App und Coach-Bot bekommen getrennte Tokens. Abmelden in der App betrifft den Bot nie.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
    }

    private var trainingSection: some View {
        Section {
            Stepper(value: $restSeconds, in: RestPreference.range, step: RestPreference.step) {
                LabeledContent("Standardpause") {
                    Text(RestPreference.label(restSeconds))
                        .typeRole(.metric)
                        .contentTransition(.numericText())
                }
            }
            .typeRole(.body)
            Toggle("Gong bei Pausenende", isOn: $restGong)
                .typeRole(.body)
            Toggle("Vibration bei Pausenende", isOn: $restHaptic)
                .typeRole(.body)
            Toggle("Aufwärmsätze vorschlagen", isOn: $suggestWarmups)
                .typeRole(.body)
            NavigationLink(String(localized: "Eigene Übungen")) { OwnExercisesView(app: app) }
                .typeRole(.body)
        } header: {
            Text("Training")
        } footer: {
            Text("Die Standardpause gilt für freies Training und hinzugefügte Übungen, Pläne bringen ihre eigene mit. Gong und Vibration spielen auch im Lautlos-Modus, solange die App läuft. Aufwärmsätze vorschlagen setzt vor jede Kraftübung mit Gewicht leere Stange, 50, 70 und 85 % des Arbeitsgewichts. Aufwärmsätze zählen nicht in Bestleistungen und Statistiken.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
    }

    private var accountSection: some View {
        Section("Konto") {
            // The shared stammkneipe.dev account (Ory): linking Apple/Google, passkeys.
            Button {
                if let url = URL(string: "https://auth.stammkneipe.dev/settings") { openURL(url) }
            } label: {
                Label("Konto verwalten", systemImage: "person.crop.circle")
            }
            Button {
                redeemingCode = true
            } label: {
                Label("Code einlösen", systemImage: "ticket")
            }
            Button {
                if let url = server.pageURL(.export) { openURL(url) }
            } label: {
                Label("Daten exportieren", systemImage: "square.and.arrow.up")
            }
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Button(role: .destructive) {
                    deleteEmail = ""
                    settings.clearDeleteError()
                    confirmingDelete = true
                } label: {
                    Label("Konto löschen", systemImage: "trash")
                        .foregroundStyle(Color.danger)
                }
                if let error = settings.deleteError {
                    Text(error.userMessage)
                        .typeRole(.footnote)
                        .foregroundStyle(Color.danger)
                }
                Text(AccountDeletionText.loginAccountNote)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
            Button("Abmelden") { settings.signOut() }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private func issue(_ path: String) -> some View {
        if let message = settings.profileIssues[path] {
            Text(message)
                .typeRole(.footnote)
                .foregroundStyle(Color.danger)
        }
    }
}

private struct TokenRow: View {
    let token: ApiTokenInfo

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            HStack {
                Text(token.name)
                    .typeRole(.body)
                    .strikethrough(token.isRevoked)
                    .foregroundStyle(token.isRevoked ? Color.inkTertiary : Color.ink)
                if token.isRevoked {
                    Spacer()
                    Text("widerrufen")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
            Text(caption)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }

    private var caption: String {
        let created = String(localized: "angelegt \(token.createdAt.formatted(date: .numeric, time: .omitted))")
        guard let used = token.lastUsedAt else { return String(localized: "\(created) · nie genutzt") }
        return String(localized: "\(created) · zuletzt genutzt \(used.formatted(date: .numeric, time: .shortened))")
    }
}
