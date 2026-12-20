import SwiftUI

/// "Trainingspläne": Makarra's plans on top, own plans below.
struct ProgramListView: View {
    let programs: ProgramModel
    let planning: PlanningModel
    /// Opens a plan's detail on the tab's path, for the one the composer just created.
    let openProgram: (String) -> Void
    @State private var doomed: Program?
    @State private var composing = false
    @AppStorage(EquipmentPreference.key) private var equipmentRaw = EquipmentPreference.unsetRaw

    var body: some View {
        content
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Trainingspläne")
            .confirmationDialog("Plan löschen?", item: $doomed, titleVisibility: .visible) { program in
                Button("Löschen", role: .destructive) { Task { await programs.delete(program) } }
            } message: { program in
                Text("„\(program.shownTitle)“ wird gelöscht. Ein laufender Plan behält seine Kopie.")
            }
            .logErrorAlert(programs.error) { programs.clearError() }
            .refreshable { await programs.load() }
            .sheet(isPresented: $composing) {
                ProgramComposer(programs: programs, planning: planning) { openProgram($0.id) }
            }
    }

    @ViewBuilder
    private var content: some View {
        switch programs.programs {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .failed(let error):
            ContentUnavailableView {
                Label("Nicht geladen", systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button("Erneut") { Task { await programs.load() } }
                    .buttonStyle(.glass)
            }
        case .loaded:
            List {
                Section {
                    // The same three questions as the Einführung, without touching the profile.
                    NavigationLink(value: ProgramsEntry.onboarding) {
                        Label("Plan finden", systemImage: "questionmark.bubble")
                    }
                }
                .listRowBackground(Color.surface)
                let equipment = EquipmentPreference.choice(raw: equipmentRaw)
                let fitting = programs.builtin.filter { equipment.fits($0.requires) }
                ForEach(CategorySections.group(fitting, by: \.section)) { section in
                    Section(section.category.label) {
                        ForEach(section.items) { program in
                            NavigationLink(value: ProgramRoute(id: program.id)) { ProgramRow(program: program) }
                        }
                    }
                    .listRowBackground(Color.surface)
                }
                if fitting.count < programs.builtin.count {
                    Section {
                        Text("Pläne, die mehr Ausstattung brauchen, sind ausgeblendet. Ändern unter Einstellungen › Meine Ausstattung.")
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                    .listRowBackground(Color.surface)
                }
                Section("Meine Pläne") {
                    ForEach(programs.own) { program in
                        NavigationLink(value: ProgramRoute(id: program.id)) { ProgramRow(program: program) }
                            .swipeActions {
                                Button("Löschen", systemImage: "trash", role: .destructive) { doomed = program }
                            }
                    }
                    if programs.own.isEmpty {
                        Text("Noch kein eigener Plan.")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    ownPlanEntry
                }
                .listRowBackground(Color.surface)
            }
        }
    }

    /// Without own templates there is nothing to compose from.
    @ViewBuilder
    private var ownPlanEntry: some View {
        if !planning.templates.isEmpty {
            Button { composing = true } label: {
                Label("Aus Vorlagen zusammenstellen", systemImage: "plus")
            }
        }
    }
}

/// Title, frequency, and the badges as text.
struct ProgramRow: View {
    let program: Program

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(program.shownTitle)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
            Text(ProgramFormat.frequency(sessionsPerWeek: program.sessionsPerWeek, weeks: program.weeks))
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            ProgramBadges(program: program)
        }
        .padding(.vertical, Theme.Space.unit)
    }
}

struct ProgramBadges: View {
    let program: Program

    var body: some View {
        let labels = [
            ProgramFormat.experience(program.experience),
            ProgramFormat.equipment(program.equipment),
            program.estimatedMinutes.map(ProgramFormat.minutes),
            program.requires.map(ProgramFormat.requires),
        ].compactMap(\.self)
        Text(labels.joined(separator: " · "))
            .typeRole(.footnote)
            .foregroundStyle(Color.inkTertiary)
    }
}

/// Looks the program up in the loaded list, else fetches it, so a link to the next plan works too.
struct ProgramDetailLoader: View {
    let programs: ProgramModel
    let planning: PlanningModel
    let id: String
    @State private var fetched: Loadable<Program> = .loading

    var body: some View {
        Group {
            if let program = programs.program(id: id) ?? fetched.value {
                ProgramDetailView(programs: programs, planning: planning, program: program)
            } else if case .failed(let error) = fetched {
                ContentUnavailableView {
                    Label("Nicht geladen", systemImage: "wifi.exclamationmark")
                } description: {
                    Text(error.userMessage)
                }
            } else {
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(Color.paper)
        .task(id: id) {
            guard programs.program(id: id) == nil else { return }
            fetched = await programs.fetch(id: id)
        }
    }
}
