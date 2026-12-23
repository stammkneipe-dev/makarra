import SwiftUI

/// The Einführung, one step per page. Every step but Health has "Überspringen" (App Review
/// 5.1.1(iv): the Health primer offers only "Weiter").
struct FirstRunView: View {
    @Bindable var model: FirstRunModel
    let healthAvailable: Bool
    @AccessibilityFocusState private var focusedStep: FirstRunStep?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.Space.section) {
                    controls
                    heading
                    content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Theme.Space.edge)
                .padding(.vertical, Theme.Space.row)
                .foregroundStyle(Color.ink)
            }
            .id(model.step)
            .background(Color.paper)
            .toolbarVisibility(.hidden, for: .navigationBar)
        }
        .interactiveDismissDisabled()
        .accessibilityAction(.escape) {
            if model.step.isSkippable { model.close() }
        }
    }

    private var heading: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text("Schritt \(model.step.rawValue) von \(FirstRunStep.allCases.count)")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Text(model.step.title)
                .typeRole(.title)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("first-run-heading")
        .accessibilityFocused($focusedStep, equals: model.step)
        .onAppear { focusedStep = model.step }
    }

    @ViewBuilder
    private var content: some View {
        switch model.step {
        case .welcome:
            FirstRunWelcome()
            nextButton
        case .health:
            FirstRunHealth(model: model, available: healthAvailable)
        case .planChoice:
            FirstRunPlanChoice(model: model)
        case .frequency:
            FirstRunChoices(selection: $model.answers.frequency, label: \.label)
            Text("Schon ein oder zwei Tage pro Woche bringen dich weiter. Du kannst das Ziel jederzeit ändern.")
                .typeRole(.subhead)
                .foregroundStyle(Color.inkSecondary)
            nextButton
        case .profile:
            FirstRunSubhead(String(localized: "Wie viel Erfahrung?"))
            FirstRunChoices(selection: $model.answers.experience, label: \.label)
            FirstRunSubhead(String(localized: "Welche Geräte?"))
            FirstRunChoices(selection: $model.answers.equipment, label: \.label)
            nextButton
        case .plan:
            FirstRunPlan(model: model)
        }
    }

    private var nextButton: some View {
        Button {
            if let next = model.step.next { model.step = next }
        } label: {
            Text("Weiter")
        }
        .buttonStyle(.firstRunPrimary)
        .accessibilityIdentifier("first-run-next")
    }

    /// Back and skip in the page, not the toolbar, so they grow with Dynamic Type. None on Health.
    @ViewBuilder
    private var controls: some View {
        if model.step.isSkippable {
            HStack {
                if let previous = model.step.previous, previous != .health {
                    Button { model.step = previous } label: {
                        Label("Zurück", systemImage: "chevron.backward")
                            .labelStyle(.iconOnly)
                    }
                    .buttonStyle(.firstRunQuiet)
                }
                Spacer(minLength: Theme.Space.row)
                Button("Überspringen") { model.close() }
                    .buttonStyle(.firstRunQuiet)
            }
        }
    }
}

struct FirstRunSubhead: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .typeRole(.sectionHead)
            .accessibilityAddTraits(.isHeader)
    }
}
