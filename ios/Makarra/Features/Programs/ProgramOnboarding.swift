import SwiftUI

/// For someone who never ran a plan: three questions or the whole list.
struct ProgramWelcomeCard: View {
    let programs: ProgramModel
    let planning: PlanningModel

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("Welcher Plan passt zu dir?")
                .typeRole(.sectionHead)
            Text("Ein Trainingsplan gibt dir für einige Wochen vor, was als Nächstes dran ist, und steigert die Gewichte.")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            NavigationLink {
                ProgramOnboarding(programs: programs, planning: planning)
            } label: {
                Label("Drei Fragen", systemImage: "questionmark.bubble")
                    .foregroundStyle(.white)
            }
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .buttonStyle(.glassProminent)
            .tint(Color.kraftFill)
            NavigationLink {
                ProgramListView(programs: programs, planning: planning)
            } label: {
                Label("Alle Pläne", systemImage: "list.bullet")
            }
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .buttonStyle(.glass)
        }
        .padding(.vertical, Theme.Space.row)
    }
}

/// Three inline pickers on one page; the suggestion updates as they change.
struct ProgramOnboarding: View {
    let programs: ProgramModel
    let planning: PlanningModel
    @State private var answers = ProgramAnswers()

    var body: some View {
        List {
            Section("Wie oft pro Woche?") {
                Picker("Wie oft pro Woche?", selection: $answers.frequency) {
                    ForEach(ProgramAnswers.Frequency.allCases) { Text($0.label).tag($0) }
                }
                .pickerStyle(.inline)
                .labelsHidden()
            }
            .listRowBackground(Color.surface)
            Section("Wie viel Erfahrung?") {
                Picker("Wie viel Erfahrung?", selection: $answers.experience) {
                    ForEach(ProgramAnswers.Experience.allCases) { Text($0.label).tag($0) }
                }
                .pickerStyle(.inline)
                .labelsHidden()
            }
            .listRowBackground(Color.surface)
            Section("Welche Geräte?") {
                Picker("Welche Geräte?", selection: $answers.equipment) {
                    ForEach(ProgramAnswers.Equipment.allCases) { Text($0.label).tag($0) }
                }
                .pickerStyle(.inline)
                .labelsHidden()
            }
            .listRowBackground(Color.surface)
            if let pick = ProgramSuggestion.pick(answers, programs: programs.programs.value ?? []) {
                Section {
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        ProgramRow(program: pick.best)
                        if answers.frequency == .two {
                            Text("Läuft auch mit zwei Einheiten pro Woche, dauert dann länger.")
                                .typeRole(.footnote)
                                .foregroundStyle(Color.inkSecondary)
                        }
                        NavigationLink(value: ProgramRoute(id: pick.best.id)) {
                            Label("Ansehen", systemImage: "arrow.right")
                                .foregroundStyle(.white)
                        }
                        .labelStyle(.titleAndIcon)
                        .buttonSizing(.flexible)
                        .buttonStyle(.glassProminent)
                        .tint(Color.kraftFill)
                    }
                    .padding(.vertical, Theme.Space.unit)
                } header: {
                    Text("Vorschlag")
                }
                .listRowBackground(Color.surface)
                Section("Andere Pläne") {
                    ForEach(pick.others) { program in
                        NavigationLink(value: ProgramRoute(id: program.id)) { ProgramRow(program: program) }
                    }
                }
                .listRowBackground(Color.surface)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("Trainingsplan finden")
        .navigationDestination(for: ProgramRoute.self) { route in
            ProgramDetailLoader(programs: programs, planning: planning, id: route.id)
        }
    }
}
