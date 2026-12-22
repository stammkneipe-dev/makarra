import SwiftUI

/// Pages the profile pushes. The profile is a sheet over the tabs, so its own stack owns them.
enum ProfilePage: Hashable {
    case edit
    case equipment
    case settings

    var title: LocalizedStringKey {
        switch self {
        case .edit: "Profil und Ziel bearbeiten"
        case .equipment: "Studios und Ausrüstung"
        case .settings: "Einstellungen"
        }
    }
}

/// The round profile access in the top-right corner of the main pages.
struct ProfileButton: View {
    let initials: String
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            ZStack {
                Circle().fill(Color.kraftSoft)
                if initials.isEmpty {
                    Image(systemName: "person.fill")
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Color.kraftInk)
                } else {
                    Text(initials)
                        .font(.footnote.weight(.semibold))
                        .foregroundStyle(Color.kraftInk)
                }
            }
            .frame(width: 32, height: 32)
            .frame(width: 44, height: 44)
            .contentShape(.circle)
        }
        .accessibilityLabel("Profil")
        .accessibilityIdentifier("open-profile")
    }
}

/// Name, initials, weekly goal and the latest real numbers, with the way into the existing
/// settings and the whole training history. It never shows a public profile or an earned badge.
struct ProfileView: View {
    let app: LoginState
    let model: ProfileModel
    @Binding var path: [ProfilePage]
    let openIntro: () -> Void
    let openHistory: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack(path: $path) {
            List {
                header
                numbers
                links
                StravaSection(app: app, connection: model.strava, reload: { await model.loadStrava() })
                recent
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Profil")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Schließen") { dismiss() }
                }
            }
            .task { await model.load() }
            .refreshable { await model.load() }
            .logErrorAlert(model.error) { model.error = nil }
            .navigationDestination(for: ProfilePage.self) { page in
                SettingsView(app: app, page: page, openIntro: openIntro)
            }
        }
        .tint(Color.kraftInk)
    }

    private var header: some View {
        Section {
            HStack(spacing: Theme.Space.row) {
                ZStack {
                    Circle().fill(Color.kraftSoft)
                    if model.initials.isEmpty {
                        Image(systemName: "person.fill")
                            .font(.title2)
                            .foregroundStyle(Color.kraftInk)
                    } else {
                        Text(model.initials)
                            .typeRole(.sectionHead)
                            .foregroundStyle(Color.kraftInk)
                    }
                }
                .frame(width: 56, height: 56)
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text(model.displayName.isEmpty ? String(localized: "Dein Profil") : model.displayName)
                        .typeRole(.sectionHead)
                }
            }
            .padding(.vertical, Theme.Space.unit)
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private var numbers: some View {
        if let profile = model.profile {
            Section("Kennzahlen") {
                LabeledContent("Wochenziel", value: "\(profile.weeklyStrengthTarget)")
                if let bodyweight = profile.latestBodyweight {
                    LabeledContent("Letztes Gewicht", value: "\(LogFormat.kg(bodyweight.weightKg)) · \(bodyweight.measuredOn.name())")
                }
                if let height = profile.heightCm {
                    LabeledContent("Größe", value: "\(height) cm")
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    private var links: some View {
        Section {
            NavigationLink(value: ProfilePage.edit) {
                Label(ProfilePage.edit.title, systemImage: "person.crop.circle")
            }
            NavigationLink(value: ProfilePage.equipment) {
                Label(ProfilePage.equipment.title, systemImage: "building.2")
            }
            NavigationLink(value: ProfilePage.settings) {
                Label(ProfilePage.settings.title, systemImage: "gearshape")
            }
            .accessibilityIdentifier("profile.settings")
        }
        .listRowBackground(Color.surface)
    }

    private var recent: some View {
        Section("Letzte Trainings") {
            ForEach(model.recent) { workout in
                WorkoutRow(workout: workout)
            }
            Button("Alle Trainings", systemImage: "list.bullet.rectangle") {
                openHistory()
                dismiss()
            }
        }
        .listRowBackground(Color.surface)
    }
}
