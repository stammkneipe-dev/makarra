import SwiftUI

/// Each profile page owns a separate draft. The profile stack supplies navigation and dismissal.
struct SettingsView: View {
    @State private var settings: SettingsModel
    @State private var appIcon = AppIconModel(switcher: UIApplication.shared)
    @State private var draft: ProfileDraft?
    @State private var confirmingDelete = false
    @State private var deleteEmail = ""
    @State private var redeemingCode = false
    @State private var coach = false
    @State private var exportFile: SharedExport?
    @State private var exporting = false
    @Environment(\.openURL) private var openURL
    @AppStorage(RestPreference.key) private var restSeconds = RestPreference.defaultSeconds
    @AppStorage(RestCuePreference.gongKey) private var restGong = RestCuePreference.defaultOn
    @AppStorage(RestCuePreference.hapticKey) private var restHaptic = RestCuePreference.defaultOn
    @AppStorage(WarmupPreference.key) private var suggestWarmups = WarmupPreference.defaultOn
    @AppStorage(KeepScreenOnPreference.key) private var keepScreenOn = KeepScreenOnPreference.defaultOn
    @AppStorage(EquipmentPreference.key) private var equipmentRaw = EquipmentPreference.unsetRaw

    private let server: APIServer
    private let health: HealthSync
    private let app: LoginState
    /// Opens the Einführung again; `MainTabs` owns it.
    private let openIntro: () -> Void
    private let page: ProfilePage

    init(app: LoginState, page: ProfilePage, openIntro: @escaping () -> Void) {
        self.openIntro = openIntro
        self.page = page
        _settings = State(initialValue: SettingsModel(app: app))
        server = app.server
        health = HealthSync(app: app)
        self.app = app
    }

    var body: some View {
        content
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(page.title)
            .task { await load() }
            .refreshable { await load() }
            .onChange(of: settings.account?.profile) { _, profile in
                if let profile { draft = ProfileDraft(profile) }
            }
            .alert("Fehler", item: $settings.actionError) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text(error.userMessage)
            }
            .sheet(isPresented: $redeemingCode) { CodeRedeemSheet(app: app) }
            .sheet(item: $exportFile) { SharedExportSheet(export: $0) }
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

    private func load() async {
        await settings.load()
        if page == .equipment { await app.gymStore.load(using: app) }
    }

    @ViewBuilder
    private var content: some View {
        // Device actions (Abmelden, Health, reminder, local settings) never depend on the remote
        // account sections loading; offline users can always sign out or disconnect Health (#27).
        List {
            if page == .settings {
                Section {
                    Button("KI-Coach") { coach = true }
                        .sheet(isPresented: $coach) { AICoach(app: app) }
                    NavigationLink("Eigene Übungen") { OwnExercisesView(app: app) }
                    NavigationLink("Meine Ausstattung") { OwnedEquipmentView() }
                }
                .listRowBackground(Color.surface)
            }
            if page == .equipment { gymsSection }
            switch settings.phase {
            case .loading:
                Section {
                    ProgressView()
                        .frame(maxWidth: .infinity, minHeight: 160)
                }
                .listRowBackground(Color.clear)
            case .failed(let error):
                Section {
                    ContentUnavailableView {
                        Label("Nicht geladen", systemImage: "wifi.exclamationmark")
                    } description: {
                        Text(error.userMessage)
                    } actions: {
                        Button("Erneut") { Task { await settings.load() } }
                            .buttonStyle(.glass)
                    }
                }
                .listRowBackground(Color.clear)
            case .loaded(let account):
                switch page {
                case .edit:
                    profileSection
                case .equipment:
                    platesSection
                case .settings:
                    Section {
                        Text("Angemeldet als \(account.profile.displayName) (\(account.email))")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                            .listRowBackground(Color.surface)
                    }
                }
            }
            if page == .settings { generalSections }
        }
    }

    @ViewBuilder
    private var generalSections: some View {
        trainingSection
        ReminderSection(app: app)
        HealthSettingsSection(health: health)
        AppIconSection(model: appIcon)
        if case .loaded(let account) = settings.phase {
            accountSection
            coachBotSection(account.tokens)
        }
        DiagnosticsSection(app: app)
        Section {
            Button("Einführung ansehen", systemImage: "sparkles", action: openIntro)
        }
        .listRowBackground(Color.surface)
        Section {
            Button("Abmelden") { settings.signOut() }
        } footer: {
            Text("Nur dieses Gerät meldet sich ab. Der Coach-Bot bleibt verbunden.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
        Section {
            Text(AppName.current)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
        }
    }

    @ViewBuilder
    private var profileSection: some View {
        if let binding = Binding($draft) {
            Section {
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
                    issue("weekly_strength_target")
                }
                limitationToggles(binding)
                let title: LocalizedStringKey = settings.profileSaved ? "Gespeichert" : "Speichern"
                Button {
                    let current = binding.wrappedValue
                    Task { await settings.saveProfile(current) }
                } label: {
                    Text(title)
                        .font(.body)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityRepresentation { EmptyView() }
                        .accessibilityHidden(true)
                }
                .accessibilityLabel(Text(title))
            } header: {
                Text("Profil").foregroundStyle(Color.ink)
            }
            .listRowBackground(Color.surface)
        }
    }

    /// Marked joints (issue #438): new plans, templates and proposals leave out exercises that
    /// heavily load them. Saved with the profile.
    @ViewBuilder
    private func limitationToggles(_ binding: Binding<ProfileDraft>) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text("Einschränkungen")
                .typeRole(.subhead)
            ForEach(LimitedJoint.allCases) { joint in
                Toggle(joint.title, isOn: Binding(
                    get: { binding.wrappedValue.limitedJoints.contains(joint.rawValue) },
                    set: { on in
                        if on {
                            binding.wrappedValue.limitedJoints.append(joint.rawValue)
                        } else {
                            binding.wrappedValue.limitedJoints.removeAll { $0 == joint.rawValue }
                        }
                    }
                ))
            }
            Text("Neue Pläne und Vorschläge meiden stark belastende Übungen. Das ersetzt keine ärztliche oder physiotherapeutische Beratung.")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
        }
    }

    /// Bar weight and the plates this gym has (ADR-029); saved with the profile, shown in the live workout.
    @ViewBuilder
    private var platesSection: some View {
        if let binding = Binding($draft) {
            Section {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Stepper(value: binding.barKg, in: PlateSettings.barRange, step: 0.5) {
                        VStack(alignment: .leading, spacing: Theme.Space.unit) {
                            Text("Stangengewicht")
                            Text("\(WeightInput.text(for: binding.wrappedValue.barKg)) kg")
                                .typeRole(.metric)
                                .contentTransition(.numericText())
                        }
                    }
                    .typeRole(.body)
                    issue("bar_weight_kg")
                }
                PlateBar(
                    perSide: PlateSettings.allPlates.filter(binding.wrappedValue.enabledPlatesKg.contains),
                    settings: binding.wrappedValue.settings,
                    height: 36,
                    maxWidth: 220
                )
                .accessibilityHidden(true)
                ForEach(PlateSettings.allPlates, id: \.self) { plate in
                    HStack {
                        Text("\(WeightInput.text(for: plate)) kg")
                            .typeRole(.body)
                        Spacer(minLength: Theme.Space.row)
                        colorMenu(plate, binding)
                        Toggle(
                            "\(WeightInput.text(for: plate)) kg",
                            isOn: Binding(
                                get: { binding.wrappedValue.plateEnabled(plate) },
                                set: { binding.wrappedValue.setPlate(plate, enabled: $0) }
                            )
                        )
                        .labelsHidden()
                        .accessibilityLabel("\(WeightInput.text(for: plate)) kg")
                    }
                }
                Button { binding.wrappedValue.resetColors() } label: {
                    Text("Standardfarben")
                        .typeRole(.body)
                }
                Button {
                    let current = binding.wrappedValue
                    Task { await settings.saveProfile(current) }
                } label: {
                    Label(settings.profileSaved ? "Gespeichert" : "Speichern", systemImage: settings.profileSaved ? "checkmark" : "square.and.arrow.down")
                }
            } header: {
                Text("Hantelscheiben")
            } footer: {
                Text("Nur Scheiben einschalten, die es in deinem Gym gibt. Die App zeigt sie im Training pro Seite an — auch offline, mit der zuletzt geladenen Einstellung.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            .listRowBackground(Color.surface)
        }
    }

    /// The gyms and home locations, with the active one's equipment for the pickers (#291).
    private var gymsSection: some View {
        Section {
            NavigationLink {
                OwnedEquipmentView()
            } label: {
                LabeledContent("Meine Ausstattung", value: EquipmentPreference.choice(raw: equipmentRaw).summary)
            }
            .typeRole(.body)
            NavigationLink {
                GymsView(app: app)
            } label: {
                LabeledContent("Studio", value: studioValue)
            }
            .typeRole(.body)
            .accessibilityIdentifier("settings.studio")
        } header: {
            Text("Geräte")
        } footer: {
            Text("Meine Ausstattung zeigt nur Pläne und fertige Trainings, die du damit machen kannst. Sie bleibt auf diesem Gerät. Das aktive Gym bevorzugt seine Geräte in der Übungsauswahl und bei Tauschvorschlägen.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
    }

    private var studioValue: String {
        if let active = app.gymStore.active { return active.name }
        if app.gymStore.gyms.isEmpty { return String(localized: "Keins") }
        return String(localized: "Keine Präferenz")
    }

    /// The fixed palette for one plate (ADR-029): swatch and name, never color-only.
    private func colorMenu(_ plate: Double, _ binding: Binding<ProfileDraft>) -> some View {
        let selected = binding.wrappedValue.colorKey(for: plate)
        return Menu {
            ForEach(PlateSettings.paletteKeys, id: \.self) { key in
                Button { binding.wrappedValue.setColor(plate, key: key) } label: {
                    Label {
                        Text(verbatim: PlateColorName.name(forKey: key))
                    } icon: {
                        Image(systemName: binding.wrappedValue.colorKey(for: plate) == key ? "checkmark.circle.fill" : "circle.fill")
                            .foregroundStyle(PlateStyle.color(forKey: key))
                    }
                }
            }
        } label: {
            HStack(spacing: Theme.Space.unit) {
                Circle()
                    .fill(PlateStyle.color(forKey: selected))
                    .frame(width: 18, height: 18)
                    .overlay { Circle().strokeBorder(Color.inkTertiary, lineWidth: 1) }
                Text(verbatim: PlateColorName.name(forKey: selected))
                    .typeRole(.body)
            }
        }
        .accessibilityLabel("\(WeightInput.text(for: plate)) kg, \(String(localized: "Farbe")) \(PlateColorName.name(forKey: selected))")
    }

    private func coachBotSection(_ tokens: [ApiTokenInfo]) -> some View {
        Section {
            NavigationLink {
                ApiTokensView(settings: settings, server: server)
            } label: {
                LabeledContent("API-Token", value: tokens.filter { !$0.isRevoked }.count, format: .number)
            }
            .typeRole(.body)
        } header: {
            Text("Für Entwickler und Coach-Bot")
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
            VStack(spacing: Theme.Space.row) {
                settingToggle("Bildschirm im Training an lassen", isOn: $keepScreenOn, identifier: "settings.keep-screen-on")
                Divider()
                settingToggle("Aufwärmsätze vorschlagen", isOn: $suggestWarmups)
                Divider()
                settingToggle("Gong bei Pausenende", isOn: $restGong)
                Divider()
                settingToggle("Vibration bei Pausenende", isOn: $restHaptic)
            }
            .toggleStyle(.switch)
        } header: {
            SectionTitle(title: "Training")
        } footer: {
            Text("Die Standardpause gilt für freies Training und hinzugefügte Übungen, Pläne bringen ihre eigene mit. Gong und Vibration spielen auch im Lautlos-Modus, solange die App läuft. Aufwärmsätze vorschlagen setzt vor jede Kraftübung mit Gewicht leere Stange, 50, 70 und 85 % des Arbeitsgewichts. Aufwärmsätze zählen nicht in Bestleistungen und Statistiken. Bildschirm im Training an lassen verhindert, dass der Bildschirm während eines laufenden Trainings dimmt oder sperrt. Das kostet mehr Akku. Im Energiesparmodus oder mit adaptiver Energie kann iOS das Gerät trotzdem schlafen lassen; mit der Seitentaste sperrst du jederzeit.")
                .font(.caption)
                .foregroundStyle(Color.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .listRowBackground(Color.surface)
    }

    /// The visible label wraps beside the switch; the switch carries the label for VoiceOver and
    /// the audit, so the text is not read twice.
    private func settingToggle(_ title: LocalizedStringKey, isOn: Binding<Bool>, identifier: String = "") -> some View {
        HStack(spacing: Theme.Space.row) {
            Text(title)
                .font(.body)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityRepresentation { EmptyView() }
                .accessibilityHidden(true)
            Spacer(minLength: Theme.Space.row)
            Toggle(isOn: isOn) { EmptyView() }
                .labelsHidden()
                .accessibilityLabel(Text(title))
                .accessibilityIdentifier(identifier)
        }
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
                exporting = true
                Task {
                    exportFile = await settings.export()
                    exporting = false
                }
            } label: {
                HStack {
                    Label("Daten exportieren", systemImage: "square.and.arrow.up")
                    if exporting {
                        Spacer()
                        ProgressView()
                    }
                }
            }
            .disabled(exporting)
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

/// The export ready to leave the app: In Dateien sichern, AirDrop and Mail from one share sheet.
private struct SharedExportSheet: View {
    let export: SharedExport
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: Theme.Space.section) {
            Text(export.name)
                .typeRole(.body)
                .foregroundStyle(Color.inkSecondary)
            ShareLink(item: export, preview: SharePreview(export.name, image: Image(systemName: "doc.text"))) {
                Label("Teilen", systemImage: "square.and.arrow.up")
            }
            .buttonStyle(.glass)
            Button("Fertig") { dismiss() }
        }
        .padding(Theme.Space.section)
        .presentationDetents([.height(220)])
    }
}
