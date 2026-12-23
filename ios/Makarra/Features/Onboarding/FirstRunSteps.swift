import SwiftUI

struct FirstRunWelcome: View {
    var body: some View {
        Text("Makarra ist dein Trainingslog für Kraft, Rad, Schwimmen und Gewicht. Ein Trainingsplan sagt dir, was als Nächstes dran ist, und steigert die Gewichte.")
            .typeRole(.body)
        Label("Der Wochenring zeigt, wie viele Krafttrainings du diese Woche geschafft hast.", systemImage: "circle.dashed")
            .typeRole(.body)
        Label("Drei kurze Fragen, dann schlägt Makarra dir einen Plan vor.", systemImage: "questionmark.bubble")
            .typeRole(.body)
    }
}

/// One choice out of a few, as full-width rows that grow with Dynamic Type.
struct FirstRunChoices<Value: Hashable & Identifiable & CaseIterable>: View where Value.AllCases: RandomAccessCollection {
    @Binding var selection: Value
    let label: KeyPath<Value, String>

    var body: some View {
        VStack(spacing: Theme.Space.row) {
            ForEach(Value.allCases) { value in
                let chosen = value == selection
                Button { selection = value } label: {
                    HStack {
                        Text(value[keyPath: label])
                            .typeRole(.body)
                            .foregroundStyle(chosen ? Color.white : Color.ink)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                            .foregroundStyle(chosen ? Color.white : Color.inkTertiary)
                            .accessibilityHidden(true)
                    }
                    .padding(Theme.Space.cardPad)
                    // Makarra's orange, the tint of the prominent buttons; white reads on it in both modes.
                    .background(chosen ? Color.kraftFill : Color.surface, in: .rect(cornerRadius: Theme.Radius.control))
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(chosen ? [.isSelected] : [])
            }
        }
    }
}

/// Fennra's primer: what Makarra reads and writes, one "Weiter" that opens the iOS sheet, then
/// a status line and one "Weiter" on.
struct FirstRunHealth: View {
    let model: FirstRunModel
    let available: Bool
    @Environment(\.scenePhase) private var scenePhase
    @AccessibilityFocusState private var statusFocused: Bool

    var body: some View {
        if !available {
            Text("Apple Health ist auf diesem Gerät nicht verfügbar. Du kannst alles von Hand eintragen.")
                .typeRole(.body)
            next
        } else if model.health == .initial {
            Text("Du entscheidest, was Makarra lesen und schreiben darf. Ohne Apple Health trägst du alles von Hand ein.")
                .typeRole(.body)
            note(String(localized: "Trainings"), HealthPermissionCopy.workouts)
            note(String(localized: "Körpergewicht"), HealthPermissionCopy.bodyMass)
            Text("Tippe auf „Weiter“, um den Apple-Health-Dialog zu öffnen.")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            button { Task { await model.requestHealth() } }
        } else if model.health == .running {
            ProgressView()
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active { model.appBecameActive() }
                }
            Text("Warte auf Apple Health …")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            skip
        } else if model.health == .failed {
            Text("Apple Health hat nicht geantwortet. Du kannst es erneut versuchen oder alles von Hand eintragen.")
                .typeRole(.body)
                .accessibilityFocused($statusFocused)
                .onAppear { statusFocused = true }
            button { Task { await model.requestHealth() } }
            skip
        } else {
            Text("Apple Health ist eingerichtet. Was du erlaubt hast, änderst du in der Health-App unter „Teilen → Apps → Makarra“.")
                .typeRole(.body)
                .accessibilityFocused($statusFocused)
                .onAppear { statusFocused = true }
            next
        }
    }

    private var skip: some View {
        Button { model.declineHealth() } label: {
            Text("Ohne Apple Health weiter")
        }
        .buttonStyle(.firstRunSecondary)
        .accessibilityIdentifier("first-run-health-skip")
    }

    private var next: some View {
        button { if let step = model.step.next { model.step = step } }
    }

    private func button(_ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text("Weiter")
        }
        .buttonStyle(.firstRunPrimary)
        .accessibilityIdentifier("first-run-next")
    }

    private func note(_ title: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(title).typeRole(.sectionHead)
            Text(text).typeRole(.subhead).foregroundStyle(Color.inkSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(Theme.Space.cardPad)
        .background(Color.surface, in: .rect(cornerRadius: Theme.Radius.card))
        .accessibilityElement(children: .combine)
    }
}

/// The self path's last page: the local suggestion, no coach entry (the coach came earlier).
struct FirstRunPlan: View {
    let model: FirstRunModel
    @State private var opening: String?

    private var saving: Bool { model.finishState == .saving }

    private var failure: APIError? {
        if case .failed(let error) = model.finishState { error } else { nil }
    }

    var body: some View {
        Text("Dein Wochenziel: \(model.answers.frequency.weeklyTarget) Krafttrainings")
            .typeRole(.body)
        Group {
            if let failure {
                Text("Das Wochenziel konnte nicht gespeichert werden: \(failure.userMessage)")
                    .typeRole(.subhead).foregroundStyle(Color.danger)
                Button("Erneut versuchen") { finish(opening) }.buttonStyle(.firstRunPrimary)
                Button("Ohne Speichern fortfahren") { model.skipFinish(opening: opening) }
                    .buttonStyle(.firstRunSecondary)
            } else {
                localPlan
                Button("Später entscheiden") { finish(nil) }.buttonStyle(.firstRunQuiet)
            }
        }
        .disabled(saving)
    }

    @ViewBuilder private var localPlan: some View {
        switch model.programs {
        case .loading:
            FirstRunPlanCard(program: nil)
        case .loaded, .failed:
            // `pick` falls back to the first built-in plan when the suggested id is missing.
            if let pick = model.suggestion {
                FirstRunPlanCard(program: pick.best)
                Button("Plan ansehen") { finish(pick.best.id) }.buttonStyle(.firstRunPrimary)
            }
        }
    }

    private func finish(_ id: String?) {
        opening = id
        Task { await model.finish(opening: id) }
    }
}

/// "Wie willst du planen?": the coach first, self-planning always available, never stranded.
struct FirstRunPlanChoice: View {
    let model: FirstRunModel
    @State private var available: Bool?
    @State private var coach = false

    var body: some View {
        Text("Der KI-Coach fragt dich nach deinem Ziel und stellt dir einen Plan zusammen. Oder du planst selbst in drei kurzen Schritten.")
            .typeRole(.body)
            .task { available = await AICoach.available(in: model.app) }
        Group {
            if available == true {
                Button("Mit KI-Coach planen") { coach = true }
                    .buttonStyle(.firstRunPrimary)
                    .accessibilityIdentifier("first-run-coach")
                Button("Selbst planen") { model.step = .frequency }
                    .buttonStyle(.firstRunSecondary)
            } else {
                if available == false {
                    Text("Der KI-Coach ist gerade nicht erreichbar. Du kannst selbst planen.")
                        .typeRole(.subhead).foregroundStyle(Color.inkSecondary)
                }
                Button("Selbst planen") { model.step = .frequency }
                    .buttonStyle(.firstRunPrimary)
            }
        }
        .sheet(isPresented: $coach) {
            AICoach(app: model.app, kickoff: true) {
                await model.finishCoach()
            }
        }
    }
}

/// The suggested plan as the server describes it; a redacted placeholder while the list loads.
struct FirstRunPlanCard: View {
    let program: Program?

    var body: some View {
        if let program {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                Text("Vorschlag").typeRole(.footnote).foregroundStyle(Color.inkSecondary)
                Text(program.shownTitle).typeRole(.sectionHead)
                Text(ProgramFormat.frequency(sessionsPerWeek: program.sessionsPerWeek, weeks: program.weeks))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                if let description = program.shownDescription {
                    Text(description).typeRole(.body)
                }
            }
            .modifier(FirstRunCard())
            .accessibilityElement(children: .combine)
        } else {
            // Shapes only: no sample plan text that could be read as a real suggestion.
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                Text(verbatim: String(repeating: " ", count: 24)).typeRole(.sectionHead)
                Text(verbatim: String(repeating: " ", count: 32)).typeRole(.subhead)
                Text(verbatim: String(repeating: " ", count: 40)).typeRole(.body)
            }
            .redacted(reason: .placeholder)
            .modifier(FirstRunCard())
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Lädt")
        }
    }
}

private struct FirstRunCard: ViewModifier {
    func body(content: Content) -> some View {
        content
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(Theme.Space.cardPad)
            .background(Color.surface, in: .rect(cornerRadius: Theme.Radius.card))
    }
}
