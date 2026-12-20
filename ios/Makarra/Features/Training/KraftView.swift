import SwiftUI

/// The Kraft tab: plans when idle, the live workout while one runs.
struct KraftView: View {
    /// Owned by `MainTabs`, which also shows the workout above the tab bar.
    let training: TrainingModel
    @State private var stats: KraftStatsModel
    @State private var planning: PlanningModel
    @State private var programs: ProgramModel
    /// One path for every push in the tab. Closure links and value links in the same stack
    /// disagree about the order of the pages, so the program flow pushes values only.
    @State private var path = NavigationPath()
    private let router = IntentRouter.shared
    private let app: LoginState

    init(app: LoginState, training: TrainingModel) {
        self.app = app
        self.training = training
        _stats = State(initialValue: KraftStatsModel(app: app))
        _planning = State(initialValue: PlanningModel(app: app))
        _programs = State(initialValue: ProgramModel(app: app))
    }

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if training.draft != nil {
                    LiveTrainingView(training: training)
                } else {
                    PlanOverview(training: training, stats: stats, planning: planning, programs: programs, widgets: WidgetSync(app: app), path: $path)
                }
            }
            .background(Color.paper)
        }
        .onChange(of: router.pending, initial: true) { _, request in
            guard request == .startWorkout else { return }
            router.pending = nil
            training.startFree()
        }
        .onChange(of: training.draft) { _, draft in
            // The live workout replaces the root, so a page pushed above it would hide it.
            if draft != nil { path = NavigationPath() }
        }
    }
}

private struct PlanOverview: View {
    let training: TrainingModel
    let stats: KraftStatsModel
    let planning: PlanningModel
    let programs: ProgramModel
    let widgets: WidgetSync
    @Binding var path: NavigationPath
    @State private var howTo: ExerciseRef?
    @State private var doomed: Plan?
    @State private var planSheet: PlanSheetRequest?
    @State private var savingTemplate: TemplateSaveRequest?
    @State private var sharing: StrengthWorkout?
    @State private var builder: SessionBuilderModel?
    @State private var coach = false
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        content
            .navigationTitle(AppTab.kraft.title)
            .sheet(isPresented: $coach, onDismiss: { Task { await reload() } }) { AICoach(app: training.app) }
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("KI-Coach") { coach = true }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        builder = SessionBuilderModel(app: training.app)
                    } label: {
                        Label("Nach Muskelgruppen", systemImage: "figure.strengthtraining.traditional")
                    }
                    .accessibilityIdentifier("open-session-builder")
                }
            }
            .task { await reload() }
            .refreshable { await reload() }
            // The app may stay open or suspended over midnight, and the coach or MCP may add plans
            // meanwhile: reload on a new day or a load older than `TrainingModel.maxPlanAge`.
            .onChange(of: scenePhase) { _, phase in
                if phase == .active { Task { await reloadIfStale() } }
            }
            .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in
                Task { await reloadIfStale() }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
                Task { await reloadIfStale() }
            }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: training.app, ref: ref)
            }
            .sheet(item: $builder) { model in
                SessionBuilderSheet(model: model) { exercises in
                    training.start(with: exercises)
                }
            }
            .sheet(item: $planSheet, onDismiss: { Task { await training.load() } }) { request in
                PlanSheet(planning: planning, prefill: request.prefill) { training.start(plan: $0) }
            }
            .confirmationDialog("Plan löschen?", item: $doomed, titleVisibility: .visible) { plan in
                Button("Löschen", role: .destructive) { Task { await training.delete(plan: plan) } }
            } message: { plan in
                Text("„\(plan.title)“ wird gelöscht.")
            }
            .logErrorAlert(training.planError) { training.clearPlanError() }
            .alert("Training gespeichert", item: unmarkedPlan) { pending in
                Button("Erneut versuchen") { Task { await training.retryPlanCompletion(pending) } }
                Button("Später", role: .cancel) { training.dismissUnmarkedPlan() }
            } message: { _ in
                Text("Der Plan konnte nicht als erledigt markiert werden. Das Training ist im Verlauf.")
            }
            .saveAsTemplatePrompt(app: training.app, request: $savingTemplate) { await planning.load() }
            // Outside the list: see FinishedWorkoutSection.
            .fullScreenCover(item: $sharing) { workout in
                WorkoutShareEditor(workout: workout, durationSeconds: training.finishedDurationSeconds, app: training.app)
            }
            .navigationDestination(for: ExerciseProgress.self) { progress in
                ExerciseProgressDetail(app: stats.app, progress: progress)
            }
            .navigationDestination(for: MuscleDetailRoute.self) { MuscleVolumeDetail(model: stats.muscles, muscle: $0.muscle) }
            .navigationDestination(for: ProgramsEntry.self) { entry in
                switch entry {
                case .list: ProgramListView(programs: programs, planning: planning, openProgram: openProgram)
                case .onboarding: ProgramOnboarding(programs: programs, planning: planning)
                }
            }
            .navigationDestination(for: ProgramRoute.self) { route in
                ProgramDetailLoader(programs: programs, planning: planning, id: route.id)
            }
            .logErrorAlert(programs.error) { programs.clearError() }
            // The ring and progression include the new session at once, without pull-to-refresh (#143).
            .onChange(of: training.finished) { _, finished in
                guard finished != nil else { return }
                Task {
                    await programs.reloadRun()
                    await stats.load()
                }
            }
            .onChange(of: IntentRouter.shared.programsChanged) { Task { await programs.load() } }
            .onChange(of: IntentRouter.shared.pending, initial: true) { _, request in
                guard case .showProgram(let id) = request else { return }
                IntentRouter.shared.pending = nil
                path.append(ProgramRoute(id: id))
            }
    }

    private func openProgram(_ id: String) {
        path.append(ProgramRoute(id: id))
    }

    private var unmarkedPlan: Binding<TrainingModel.UnmarkedPlan?> {
        Binding {
            training.unmarkedPlanPromptVisible ? training.unmarkedPlan : nil
        } set: { if $0 == nil { training.dismissUnmarkedPlan() } }
    }

    private func card(_ plan: Plan, showsDate: Bool, start: (() -> Void)?) -> some View {
        PlanCard(plan: plan, showsDate: showsDate, programLine: plan.programLine(run: programs.run), open: { howTo = $0 }, start: start)
            .swipeActions {
                Button("Löschen", systemImage: "trash", role: .destructive) { doomed = plan }
                if plan.status == .planned {
                    Button("Überspringen", systemImage: "forward") { Task { await training.skip(plan: plan) } }
                }
            }
    }

    private func reload() async {
        await training.load()
        await stats.load()
        await planning.load()
        await programs.load()
        await widgets.refresh()
    }

    private func reloadIfStale() async {
        // A recording workout keeps the app running in the background; the load waits for the foreground.
        guard scenePhase == .active, training.plansStale else { return }
        await reload()
    }

    @ViewBuilder
    private var content: some View {
        switch training.phase {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .failed(let error):
            ContentUnavailableView {
                Label("Nicht geladen", systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button("Erneut") { Task { await training.load() } }
                    .buttonStyle(.glass)
            }
        case .loaded(let today, let upcoming):
            let todayFirst = KraftLayout.todayFirst(today: today, run: programs.run)
            List {
                if training.draftSaveFailed {
                    DraftSaveWarning { training.retryDraftSave() }
                }
                if let pending = training.unmarkedPlan, !training.unmarkedPlanPromptVisible {
                    Section {
                        VStack(alignment: .leading, spacing: Theme.Space.unit) {
                            Text("Der Plan konnte nicht als erledigt markiert werden. Das Training ist im Verlauf.")
                                .typeRole(.footnote)
                                .foregroundStyle(Color.inkSecondary)
                            Button("Erneut versuchen") { Task { await training.retryPlanCompletion(pending) } }
                                .typeRole(.footnote)
                        }
                        .listRowBackground(Color.surface)
                    }
                }
                if let finished = training.finished {
                    FinishedWorkoutSection(workout: finished, saveAsTemplate: { savingTemplate = $0 }, share: { sharing = finished }) {
                        training.finished = nil
                    }
                }
                if !todayFirst { programSection }
                todaySection(today)
                KraftWeekSection(stats: stats)
                if todayFirst { programSection }
                if !upcoming.isEmpty {
                    Section("Demnächst") {
                        ForEach(upcoming) { plan in
                            card(plan, showsDate: true, start: nil)
                        }
                    }
                    .listRowBackground(Color.surface)
                }
                PlanningSections(planning: planning, startFree: { training.startFree() }, sheet: $planSheet, showsActions: !today.isEmpty)
                KraftStatsSections(stats: stats)
            }
            .scrollContentBackground(.hidden)
        }
    }

    private var programSection: some View {
        ProgramSection(programs: programs, planning: planning, start: { training.start(plan: $0) }, path: $path)
    }

    /// Today's plans, or without one the empty state with "Ohne Plan starten" and "Training planen".
    /// The header stays the section's one "Heute"; the empty title says the rest (#318).
    private func todaySection(_ today: [Plan]) -> some View {
        Section("Heute") {
            if today.isEmpty {
                ContentUnavailableView {
                    Label("Nichts geplant", systemImage: "calendar")
                } description: {
                    Text("Übungen kannst du beim Training hinzufügen.")
                } actions: {
                    PlanningActions(
                        plan: { planSheet = PlanSheetRequest(prefill: nil) },
                        startFree: { training.startFree() },
                        todayFirst: KraftLayout.todayFirst(today: today, run: programs.run)
                    )
                }
            }
            ForEach(today) { plan in
                card(plan, showsDate: false) { training.start(plan: plan) }
            }
        }
        .listRowBackground(Color.surface)
    }
}

/// Where the Kraft tab puts what.
enum KraftLayout {
    /// A program with its own start takes precedence only when no open plan can start today.
    static func todayFirst(today: [Plan], run: ProgramRun?) -> Bool {
        today.contains { $0.status == .planned } || run?.status != .active || run?.next == nil
    }
}

private struct PlanCard: View {
    let plan: Plan
    let showsDate: Bool
    let programLine: String?
    let open: (ExerciseRef) -> Void
    let start: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack {
                Text(plan.title)
                    .typeRole(.sectionHead)
                if let author = plan.createdByName {
                    Text("von \(author)")
                        .font(.subheadline)
                }
                Spacer()
                switch plan.status {
                case .done:
                    Image(systemName: "checkmark.circle.fill")
                        .foregroundStyle(Color.kraft)
                        .accessibilityLabel("Erledigt")
                case .skipped:
                    Text("Übersprungen")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkTertiary)
                case .planned:
                    EmptyView()
                }
            }
            if showsDate {
                Text(plan.plannedOn.name())
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            if let programLine {
                Label(programLine, systemImage: "calendar.badge.checkmark")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .monospacedDigit()
            } else if let notes = plan.displayNotes {
                Text(notes)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
            ForEach(plan.exercises) { exercise in
                PlanExerciseRow(exercise: exercise, open: open)
            }
            if let start, plan.status == .planned {
                Button(action: start) {
                    Label("Training starten", systemImage: "play.fill")
                }
                // Icon and title centered together; a list row would give the Label an icon column.
                .labelStyle(.titleAndIcon)
                .buttonSizing(.flexible)
                .buttonStyle(.glassProminent)
                .tint(Color.kraftFill)
                .padding(.top, Theme.Space.unit)
            }
        }
        .padding(.vertical, Theme.Space.row)
    }
}

/// Name, sets, and the how-to button. At accessibility sizes the name gets its own line, so it
/// wraps between words instead of inside them.
private struct PlanExerciseRow: View {
    let exercise: PlanExercise
    let open: (ExerciseRef) -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(exercise.displayName)
                    .typeRole(.body)
                HStack(alignment: .firstTextBaseline) {
                    sets
                    Spacer(minLength: Theme.Space.row)
                    info
                }
            }
        } else {
            HStack(alignment: .firstTextBaseline) {
                Text(exercise.displayName)
                    .typeRole(.body)
                Spacer(minLength: Theme.Space.row)
                sets
                info
            }
        }
    }

    private var sets: some View {
        Text(exercise.setsSummary)
            .typeRole(.footnote)
            .foregroundStyle(Color.inkSecondary)
            .monospacedDigit()
    }

    private var info: some View {
        ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.displayName, open: open)
    }
}
