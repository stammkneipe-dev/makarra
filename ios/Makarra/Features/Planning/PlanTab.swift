import SwiftUI

/// The Plan tab: the current week with dates and weekdays, one day selected, and the existing
/// programs, routines and planning sheet. Starting is only offered for an open plan of today;
/// it switches to the running workout in Heute.
struct PlanTab: View {
    let app: LoginState
    let training: TrainingModel
    let profile: ProfileModel
    let openProfile: () -> Void
    let openToday: () -> Void

    @State private var model: PlanWeekModel
    @State private var planning: PlanningModel
    @State private var programs: ProgramModel
    @State private var path = NavigationPath()
    @State private var selected: CalendarDate?
    @State private var planSheet: PlanSheetRequest?
    @State private var howTo: ExerciseRef?
    @State private var doomed: Plan?

    init(
        app: LoginState,
        training: TrainingModel,
        profile: ProfileModel,
        openProfile: @escaping () -> Void,
        openToday: @escaping () -> Void
    ) {
        self.app = app
        self.training = training
        self.profile = profile
        self.openProfile = openProfile
        self.openToday = openToday
        let today = CalendarDate.today(now: Date())
        _model = State(initialValue: PlanWeekModel(app: app, week: today.map(PlanWeek.containing)))
        _selected = State(initialValue: today)
        _planning = State(initialValue: PlanningModel(app: app))
        _programs = State(initialValue: ProgramModel(app: app))
    }

    private var today: CalendarDate? { CalendarDate.today(now: Date()) }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if training.draft != nil {
                    runningSection
                }
                if model.week != nil {
                    weekSection
                    dayChips
                    daySection
                } else if case .failed(let error) = model.phase {
                    Section {
                        LoadFailedView(error: error) { await model.load() }
                    }
                    .listRowBackground(Color.surface)
                } else {
                    Section {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                    .listRowBackground(Color.surface)
                }
                programSection
                planningSection
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.plan.title)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    ProfileButton(initials: profile.initials, open: openProfile)
                }
            }
            .task {
                await reload()
                if selected == nil { selected = today ?? model.week?.start }
            }
            .refreshable { await reload() }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: app, ref: ref)
            }
            .sheet(item: $planSheet, onDismiss: { Task { await reload() } }) { request in
                PlanSheet(planning: planning, prefill: request.prefill) { plan in
                    training.start(plan: plan)
                    openToday()
                }
            }
            .confirmationDialog("Plan löschen?", item: $doomed, titleVisibility: .visible) { plan in
                Button("Löschen", role: .destructive) {
                    Task {
                        await training.delete(plan: plan)
                        await model.load()
                    }
                }
            } message: { plan in
                Text("„\(plan.title)“ wird gelöscht.")
            }
            .logErrorAlert(training.planError) { training.clearPlanError() }
            .logErrorAlert(planning.error) { planning.clearError() }
            .logErrorAlert(programs.error) { programs.clearError() }
            .navigationDestination(for: ProgramsEntry.self) { entry in
                switch entry {
                case .list:
                    ProgramListView(programs: programs, planning: planning, openProgram: { path.append(ProgramRoute(id: $0)) })
                case .onboarding:
                    ProgramOnboarding(programs: programs, planning: planning)
                }
            }
            .navigationDestination(for: ProgramRoute.self) { route in
                ProgramDetailLoader(programs: programs, planning: planning, id: route.id)
            }
            .onChange(of: IntentRouter.shared.programsChanged) { Task { await programs.load() } }
            .onChange(of: IntentRouter.shared.plansChanged) { Task { await reload() } }
            .onChange(of: IntentRouter.shared.pending, initial: true) { _, request in
                guard case .showProgram(let id) = request else { return }
                IntentRouter.shared.pending = nil
                path.append(ProgramRoute(id: id))
            }
        }
    }

    private var runningSection: some View {
        Section {
            Button(action: openToday) {
                Label("Laufendes Training öffnen", systemImage: "figure.strengthtraining.traditional")
            }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private var weekSection: some View {
        if let week = model.week {
            Section {
                HStack(spacing: Theme.Space.unit) {
                    Button {
                        Task { await shift(by: -1) }
                    } label: {
                        Image(systemName: "chevron.left").frame(minWidth: 44, minHeight: 44)
                    }
                    .accessibilityLabel("Vorherige Woche")
                    Spacer(minLength: 0)
                    VStack(spacing: 2) {
                        Text(week.contains(today ?? week.start) ? String(localized: "Diese Woche") : "\(week.start.name()) – \(week.end.name())")
                            .typeRole(.sectionHead)
                            .multilineTextAlignment(.center)
                        Text("\(week.start.description) – \(week.end.description)")
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                            .monospacedDigit()
                    }
                    Spacer(minLength: 0)
                    Button {
                        Task { await shift(by: 1) }
                    } label: {
                        Image(systemName: "chevron.right").frame(minWidth: 44, minHeight: 44)
                    }
                    .accessibilityLabel("Nächste Woche")
                }
                if !week.contains(today ?? week.start) {
                    Button("Zu dieser Woche", systemImage: "arrow.uturn.backward") {
                        Task { await showCurrentWeek() }
                    }
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    @ViewBuilder
    private var dayChips: some View {
        if let week = model.week {
            Section {
                ScrollView(.horizontal) {
                    HStack(spacing: Theme.Space.unit) {
                        ForEach(week.days, id: \.self) { day in
                            dayChip(day, in: week)
                        }
                    }
                    .padding(.vertical, Theme.Space.unit)
                }
                .scrollIndicators(.hidden)
            }
            .listRowBackground(Color.surface)
        }
    }

    private func dayChip(_ day: CalendarDate, in week: PlanWeek) -> some View {
        let isToday = day == today
        let chosen = day == selected
        let weekday = week.weekday(of: day)
        let count = model.plans(on: day).count
        return Button {
            selected = day
        } label: {
            VStack(spacing: 2) {
                Text(weekday?.short ?? "")
                    .typeRole(.caption)
                Text(day.day.formatted())
                    .typeRole(.body)
                    .monospacedDigit()
                Circle()
                    .fill(isToday ? Color.kraft : Color.clear)
                    .frame(width: 4, height: 4)
            }
            .foregroundStyle(chosen ? Color.kraftInk : Color.ink)
            .frame(minWidth: 44, minHeight: 56)
            .background(chosen ? Color.kraftSoft : Color.clear, in: .rect(cornerRadius: Theme.Radius.control))
            .overlay {
                if chosen {
                    RoundedRectangle(cornerRadius: Theme.Radius.control)
                        .strokeBorder(Color.kraftInk)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(day.name()), \(count == 1 ? String(localized: "1 Einheit") : String(localized: "\(count) Einheiten"))")
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }

    @ViewBuilder
    private var daySection: some View {
        if let day = selected, let week = model.week, week.contains(day) {
            Section {
                switch model.phase {
                case .loading:
                    ProgressView()
                        .frame(maxWidth: .infinity)
                case .failed(let error):
                    LoadFailedView(error: error) { await model.load() }
                case .loaded:
                    let plans = model.plans(on: day)
                    if plans.isEmpty {
                        ContentUnavailableView {
                            Label("Nichts geplant", systemImage: "calendar")
                        } description: {
                            Text("Für diesen Tag gibt es noch keine Einheit.")
                        } actions: {
                            Button("Training planen", systemImage: "calendar.badge.plus") {
                                planSheet = PlanSheetRequest(prefill: draft(for: day))
                            }
                            .buttonStyle(.glassProminent)
                            .tint(Color.kraftFill)
                        }
                    }
                    ForEach(plans) { plan in
                        card(plan)
                    }
                }
            } header: {
                Text(day.name())
            }
            .listRowBackground(Color.surface)
        }
    }

    private func card(_ plan: Plan) -> some View {
        let startable = plan.plannedOn == today && plan.status == .planned
        return PlanCard(
            plan: plan,
            showsDate: false,
            programLine: plan.programLine(run: programs.run),
            open: { howTo = $0 },
            start: startable ? { start(plan) } : nil
        )
        .swipeActions {
            Button("Löschen", systemImage: "trash", role: .destructive) { doomed = plan }
            if plan.status == .planned {
                Button("Überspringen", systemImage: "forward") {
                    Task {
                        await training.skip(plan: plan)
                        await model.load()
                    }
                }
            }
        }
    }

    private func start(_ plan: Plan) {
        training.start(plan: plan)
        openToday()
    }

    private var programSection: some View {
        ProgramSection(programs: programs, planning: planning, start: { plan in
            training.start(plan: plan)
            openToday()
        }, path: $path)
    }

    private var planningSection: some View {
        PlanningSections(
            planning: planning,
            startFree: {
                training.startFree()
                openToday()
            },
            sheet: $planSheet
        )
    }

    private func draft(for day: CalendarDate) -> PlanDraft {
        var draft = PlanDraft.empty()
        draft.timing = .date
        draft.date = day
        return draft
    }

    private func shift(by weeks: Int) async {
        guard let week = model.week else { return }
        let next = week.shifting(by: weeks)
        await model.show(next)
        selected = next.contains(today ?? next.start) ? (today ?? next.start) : next.start
    }

    private func showCurrentWeek() async {
        guard let today else { return }
        await model.show(PlanWeek.containing(today))
        selected = today
    }

    private func reload() async {
        await model.load()
        await training.load()
        await planning.load()
        await programs.load()
    }
}
