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
    @State private var edits: PlanEditsModel
    @State private var endurance: EnduranceModel
    @State private var path = NavigationPath()
    @State private var planSheet: PlanSheetRequest?
    @State private var howTo: ExerciseRef?
    @State private var doomed: Plan?
    @State private var moving: Plan?
    @State private var editingPlan: Plan?
    @State private var seriesRequest: PlanSeriesRequest?
    /// The 250 ms rule for the head and the day list, at the screen root.
    @State private var skeleton = SkeletonDelay()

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
        let week = PlanWeekModel(app: app, week: today.map(PlanWeek.containing))
        week.select(today)
        _model = State(initialValue: week)
        _planning = State(initialValue: PlanningModel(app: app))
        _programs = State(initialValue: ProgramModel(app: app))
        _edits = State(initialValue: PlanEditsModel(app: app))
        _endurance = State(initialValue: EnduranceModel(app: app))
    }

    private var today: CalendarDate? { CalendarDate.today(now: Date()) }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                planHead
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
                if let run = programs.run, run.status != .active {
                    programSection
                }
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
            .task { await reload() }
            .task(id: skeletonLoading) { await skeleton.wait(isLoading: skeletonLoading) }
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
            .sheet(item: $moving) { plan in
                if let today {
                    PlanMoveSheet(
                        plan: plan,
                        today: today,
                        week: model.week ?? PlanWeek.containing(plan.plannedOn),
                        plans: model.plans,
                        edits: edits,
                        onMoved: { Task { await reload() } },
                        onReload: { Task { await reload() } }
                    )
                }
            }
            .sheet(item: $editingPlan) { plan in
                if let today {
                    PlanEditSheet(
                        plan: plan,
                        planning: planning,
                        edits: edits,
                        today: today,
                        onSaved: { Task { await reload() } },
                        onReload: { Task { await reload() } }
                    )
                }
            }
            .sheet(item: $seriesRequest) { request in
                if let today {
                    PlanSeriesSheet(
                        edits: edits,
                        source: request.source,
                        sourceTitle: request.title,
                        today: today,
                        change: request.change,
                        currentWeekdays: request.currentWeekdays,
                        sessionsPerWeek: request.sessionsPerWeek,
                        onApplied: { Task { await reload() } }
                    )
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
                        shift(by: -1)
                    } label: {
                        Image(systemName: "chevron.left").frame(minWidth: 44, minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Vorherige Woche")
                    Spacer(minLength: 0)
                    VStack(spacing: 2) {
                        Text(week.contains(today ?? week.start) ? String(localized: "Diese Woche") : "\(week.start.name()) – \(week.end.name())")
                            .typeRole(.sectionHead)
                            .multilineTextAlignment(.center)
                        Text(week.rangeLabel())
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                            .multilineTextAlignment(.center)
                    }
                    Spacer(minLength: 0)
                    Button {
                        shift(by: 1)
                    } label: {
                        Image(systemName: "chevron.right").frame(minWidth: 44, minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Nächste Woche")
                }
                if !week.contains(today ?? week.start) {
                    Button("Zu dieser Woche", systemImage: "arrow.uturn.backward") {
                        showCurrentWeek()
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
                ScrollViewReader { proxy in
                    ScrollView(.horizontal) {
                        HStack(spacing: Theme.Space.unit) {
                            ForEach(week.days, id: \.self) { day in
                                dayChip(day, in: week)
                                    .id(day)
                            }
                        }
                        // Room for the selected chip's border at both scroll ends.
                        .padding(.horizontal, 2)
                        .padding(.vertical, Theme.Space.unit)
                    }
                    .scrollIndicators(.hidden)
                    .onAppear { proxy.scrollTo(model.selected, anchor: .trailing) }
                    .onChange(of: model.selected) { _, day in
                        withAnimation(Theme.Motion.standard) { proxy.scrollTo(day, anchor: .trailing) }
                    }
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    private func dayChip(_ day: CalendarDate, in week: PlanWeek) -> some View {
        let isToday = day == today
        let chosen = day == model.selected
        let weekday = week.weekday(of: day)
        let count = model.plans(on: day).count + endurance.count(on: day)
        return Button {
            model.select(day)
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
            // At large text the chips keep their width and the row scrolls instead of overlapping.
            .fixedSize(horizontal: true, vertical: false)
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
        if let day = model.selected, let week = model.week, week.contains(day) {
            Section {
                switch model.phase {
                case .loading:
                    if skeleton.shown { PlanDaySkeleton() }
                case .failed(let error):
                    LoadFailedView(error: error) { await model.load() }
                case .loaded:
                    let plans = model.plans(on: day)
                    let endurancePlans = endurance.plans(on: day)
                    if dayIsEmpty(strengthCount: plans.count, enduranceCount: endurancePlans.count) {
                        emptyDay(day)
                    }
                    ForEach(plans) { plan in
                        card(plan)
                    }
                    ForEach(endurancePlans) { plan in
                        EndurancePlanCard(plan: plan)
                    }
                }
            } header: {
                Text(day.name())
            } footer: {
                if model.plans(on: day).isEmpty, programs.run?.status == .active || !planning.routines.isEmpty {
                    Text("Wir planen automatisch für heute und die nächsten sechs Tage.")
                }
            }
            .listRowBackground(Color.surface)
        }
    }

    /// One compact call to action: white title and icon on the kraft fill, prefilled with the
    /// selected day. The planning section below drops its own Training planen meanwhile.
    private func emptyDay(_ day: CalendarDate) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Label("Nichts geplant", systemImage: "calendar")
                .typeRole(.subhead)
            Text("Für diesen Tag gibt es noch keine Einheit.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkSecondary)
            Button {
                planSheet = PlanSheetRequest(prefill: draft(for: day))
            } label: {
                Label("Training planen", systemImage: "calendar.badge.plus")
                    .foregroundStyle(.white)
            }
            .labelStyle(.titleAndIcon)
            .buttonSizing(.fitted)
            .buttonStyle(.glassProminent)
            .tint(Color.kraftFill)
            .controlSize(.regular)
        }
        .padding(.vertical, Theme.Space.unit)
    }

    private func card(_ plan: Plan) -> some View {
        let startable = plan.plannedOn == today && plan.status == .planned && plan.startedAt == nil
        let running = training.draft?.planID == plan.id
        let locked = plan.startedAt != nil || running
        return VStack(alignment: .leading, spacing: Theme.Space.row) {
            PlanCard(
                plan: plan,
                showsDate: false,
                programLine: plan.programLine(run: programs.run),
                open: { howTo = $0 },
                start: startable ? { start(plan) } : nil
            )
            if running {
                Label("Läuft gerade", systemImage: "lock")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            } else if plan.startedAt != nil {
                Label("Gestartet · gesperrt", systemImage: "lock")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            } else if plan.status == .planned, edits.canMove || edits.canEditExercises {
                HStack(spacing: Theme.Space.row) {
                    if edits.canMove {
                        Button("Verschieben", systemImage: "calendar.badge.clock") { moving = plan }
                    }
                    if edits.canEditExercises {
                        Button("Bearbeiten", systemImage: "pencil") { editingPlan = plan }
                    }
                }
                .font(.footnote)
                .buttonStyle(.borderless)
            }
        }
        .swipeActions {
            if !locked {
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
    }

    private func start(_ plan: Plan) {
        training.start(plan: plan)
        openToday()
    }

    private var planHead: some View {
        PlanHead(
            programs: programs,
            planning: planning,
            edits: edits,
            openPrograms: { path.append(ProgramsEntry.list) },
            openProgram: { path.append(ProgramRoute(id: $0)) },
            editRoutine: { planSheet = PlanSheetRequest(prefill: .from($0)) },
            changeSeries: { seriesRequest = $0 },
            showsSkeleton: skeleton.shown,
            newRoutine: {
                var draft = PlanDraft.empty()
                draft.timing = .weekly
                planSheet = PlanSheetRequest(prefill: draft)
            }
        )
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
            sheet: $planSheet,
            showsPlanAction: !emptySelectedDay
        )
    }

    /// The selected day is loaded and has no unit, so its own CTA is the one Training planen.
    private var emptySelectedDay: Bool {
        guard case .loaded = model.phase, let day = model.selected else { return false }
        return dayIsEmpty(strengthCount: model.plans(on: day).count, enduranceCount: endurance.count(on: day))
    }

    private func draft(for day: CalendarDate) -> PlanDraft {
        var draft = PlanDraft.empty()
        draft.timing = .date
        draft.date = day
        return draft
    }

    private func shift(by weeks: Int) {
        guard let week = model.week else { return }
        model.show(week.shifting(by: weeks), today: today)
        Task { await model.load() }
    }

    private func showCurrentWeek() {
        guard let today else { return }
        model.show(PlanWeek.containing(today), today: today)
        Task { await model.load() }
    }

    /// A cold week load, or the head before its run and routines answered. A refresh keeps
    /// `phase == .loaded`, so nothing here turns true again while content is on screen.
    private var skeletonLoading: Bool {
        if case .loading = model.phase { return true }
        if !planning.loaded, planning.error == nil { return true }
        return !programs.runLoaded && programs.error == nil
    }

    private func reload() async {
        await model.load()
        if let week = model.week {
            await endurance.load(from: week.start, to: week.end)
        }
        await training.load()
        await planning.load()
        await programs.load()
        await edits.load()
    }
}
