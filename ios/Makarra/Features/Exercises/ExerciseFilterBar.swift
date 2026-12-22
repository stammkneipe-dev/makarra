import SwiftUI

/// Compact filters beside the search field of the exercise pickers (#436) and the shared gym
/// switcher (#363). Native menus keep it compact; the selection is bound to local sheet state.
struct ExerciseFilterBar: View {
    let app: LoginState
    @Binding var filter: ExerciseCatalogFilter
    var respectsGym = true
    @State private var notice: GymPreferenceNotice?

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            if respectsGym { gymRow }
            filterRow
            if app.exerciseCatalog.isLoaded, !app.exerciseCatalog.supportsEquipmentFree {
                refreshHint
            }
        }
        .padding(.horizontal, Theme.Space.edge)
        .padding(.vertical, Theme.Space.row)
        .background(Color.paper)
        .alert(
            "Fehler",
            isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } }),
            presenting: notice
        ) { _ in
            Button("OK", role: .cancel) {}
        } message: { notice in
            Text(notice.message)
        }
    }

    private var equipmentFreeAvailable: Bool {
        app.exerciseCatalog.supportsEquipmentFree
    }

    @ViewBuilder
    private var gymRow: some View {
        if case .failed = app.gymStore.phase, app.gymStore.gyms.isEmpty {
            HStack(spacing: Theme.Space.unit) {
                Label("Studios nicht geladen", systemImage: "exclamationmark.triangle")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
                Spacer(minLength: Theme.Space.unit)
                Button("Erneut") {
                    Task { _ = await app.gymStore.reload(using: app) }
                }
                .typeRole(.caption)
                .accessibilityIdentifier("gym.retry")
            }
        } else if !app.gymStore.gyms.isEmpty {
            HStack(spacing: Theme.Space.unit) {
                Image(systemName: "building.2")
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
                Text("Studio")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
                Spacer(minLength: Theme.Space.unit)
                Menu {
                    ForEach(app.gymStore.gyms) { gym in
                        Button {
                            Task {
                                let result = await app.gymStore.activate(id: gym.id, using: app)
                                if let alert = GymPreferenceNotice(result) { notice = alert }
                            }
                        } label: {
                            Label {
                                Text(gym.name)
                            } icon: {
                                if gym.id == app.gymStore.active?.id {
                                    Image(systemName: "checkmark")
                                }
                            }
                        }
                        .accessibilityIdentifier("gym.preference.\(gym.id)")
                    }
                    Divider()
                    Button {
                        Task {
                            let result = await app.gymStore.clearActive(using: app)
                            if let alert = GymPreferenceNotice(result) { notice = alert }
                        }
                    } label: {
                        Label {
                            Text("Keine Präferenz")
                        } icon: {
                            if app.gymStore.active == nil {
                                Image(systemName: "checkmark")
                            }
                        }
                    }
                    .accessibilityIdentifier("gym.preference.none")
                } label: {
                    HStack(spacing: 4) {
                        Text(app.gymStore.active?.name ?? String(localized: "Keine Präferenz"))
                            .typeRole(.subhead)
                            .foregroundStyle(Color.kraftInk)
                            .lineLimit(1)
                        if app.gymStore.switching {
                            ProgressView()
                                .controlSize(.mini)
                        } else {
                            Image(systemName: "chevron.up.chevron.down")
                                .font(.caption.weight(.semibold))
                        }
                    }
                    .frame(minHeight: 32)
                    .contentShape(.rect)
                }
                .disabled(app.gymStore.switching)
                .accessibilityIdentifier("gym.switcher")
                .accessibilityLabel(Text("Studio wechseln"))
                .accessibilityValue(Text(app.gymStore.active?.name ?? String(localized: "Keine Präferenz")))
            }
        }
    }

    private var filterRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Theme.Space.unit) {
                Menu {
                    ForEach(ExerciseEquipmentFilter.allCases) { option in
                        Button {
                            filter.toggleEquipment(option)
                        } label: {
                            Label {
                                Text(option.label)
                            } icon: {
                                if filter.equipment.contains(option) {
                                    Image(systemName: "checkmark.circle.fill")
                                } else {
                                    Image(systemName: "circle")
                                }
                            }
                        }
                        .disabled(option == .equipmentFree && !equipmentFreeAvailable)
                        .accessibilityIdentifier("exercise.filter.equipment.\(option.rawValue)")
                    }
                } label: {
                    chipLabel(equipmentTitle, systemImage: "dumbbell", active: !filter.equipment.isEmpty)
                }
                .accessibilityIdentifier("exercise.filter.equipment")
                .accessibilityLabel(Text("Ausstattung"))

                Menu {
                    ForEach(ExerciseMuscleGroup.allCases) { muscle in
                        Button {
                            filter.toggleMuscle(muscle)
                        } label: {
                            Label {
                                Text(muscle.label)
                            } icon: {
                                if filter.muscles.contains(muscle) {
                                    Image(systemName: "checkmark.circle.fill")
                                } else {
                                    Image(systemName: "circle")
                                }
                            }
                        }
                        .accessibilityIdentifier("exercise.filter.muscle.\(muscle.rawValue)")
                    }
                } label: {
                    chipLabel(muscleTitle, systemImage: "figure.strengthtraining.traditional", active: !filter.muscles.isEmpty)
                }
                .accessibilityIdentifier("exercise.filter.muscle")
                .accessibilityLabel(Text("Muskelgruppe"))

                Button {
                    filter.applyHomeShortcut(equipmentFreeAvailable: equipmentFreeAvailable)
                } label: {
                    chipLabel(String(localized: "Zuhause"), systemImage: "house", active: filter.isHomeShortcutActive)
                }
                .buttonStyle(.plain)
                .disabled(!equipmentFreeAvailable)
                .opacity(equipmentFreeAvailable ? 1 : 0.45)
                .accessibilityIdentifier("exercise.filter.home")
                .accessibilityAddTraits(filter.isHomeShortcutActive ? .isSelected : [])

                if filter.isActive {
                    Button {
                        filter.clear()
                    } label: {
                        chipLabel(String(localized: "Zurücksetzen"), systemImage: "xmark.circle", active: false)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("exercise.filter.clear")
                }
            }
            .padding(.vertical, 1)
        }
    }

    private var refreshHint: some View {
        Button {
            Task { await app.exerciseCatalog.reload(using: app) }
        } label: {
            Label("Für „Ohne Geräte“ Übungsliste aktualisieren", systemImage: "arrow.clockwise")
                .typeRole(.caption)
                .frame(minHeight: 28)
        }
        .buttonStyle(.plain)
        .foregroundStyle(Color.kraftInk)
        .accessibilityIdentifier("exercise.filter.refresh")
    }

    private var equipmentTitle: String {
        guard !filter.equipment.isEmpty else { return String(localized: "Ausstattung") }
        let ordered = ExerciseEquipmentFilter.allCases.filter { filter.equipment.contains($0) }
        return ordered.map { String(localized: $0.label) }.joined(separator: ", ")
    }

    private var muscleTitle: String {
        guard !filter.muscles.isEmpty else { return String(localized: "Muskelgruppe") }
        let ordered = ExerciseMuscleGroup.allCases.filter { filter.muscles.contains($0) }
        return ordered.map { String(localized: $0.label) }.joined(separator: ", ")
    }

    private func chipLabel(_ title: String, systemImage: String, active: Bool) -> some View {
        Label(title, systemImage: systemImage)
            .typeRole(.subhead)
            .lineLimit(1)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .foregroundStyle(active ? Color.paper : Color.ink)
            .background(active ? Color.kraftInk : Color.surface, in: Capsule())
    }
}