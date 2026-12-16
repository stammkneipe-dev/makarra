import SwiftUI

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
                    NavigationLink(value: ProgramRoute(id: pick.best.id)) {
                        ProgramRow(program: pick.best)
                    }
                    .accessibilityHint("Ansehen")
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
    }
}
