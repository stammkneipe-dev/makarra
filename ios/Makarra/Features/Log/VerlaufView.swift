import SwiftUI

/// The Verlauf tab: every workout, newest first, with an Alle/Kraft/Rad/Schwimmen filter and paging.
struct VerlaufView: View {
    @State private var history: WorkoutHistory
    /// The picker's selection; `history.scope` follows once the reload for it starts.
    @State private var scope = WorkoutScope.all
    private let app: LoginState

    init(app: LoginState) {
        self.app = app
        _history = State(initialValue: WorkoutHistory(app: app))
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Filter", selection: $scope) {
                        ForEach(WorkoutScope.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }
                .listRowBackground(Color.clear)
                Section {
                    switch history.content {
                    case .loading:
                        ForEach(PlaceholderData.rides) { WorkoutRow(workout: .bike($0)).loadingPlaceholder() }
                    case .failed(let error):
                        LoadFailedView(error: error) { await history.reload() }
                    case .loaded(let workouts):
                        rows(workouts)
                    }
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.verlauf.title)
            .navigationDestination(for: Workout.self) { WorkoutDetail(workout: $0, app: app) { await history.reload() } }
            .task {
                if history.content.value == nil { await history.reload() } else { await history.reloadIfStale() }
            }
            .refreshable { await history.reload() }
            .logErrorAlert(history.error) { history.clearError() }
            .onChange(of: scope) { _, next in
                Task { await history.reload(scope: next) }
            }
            .onChange(of: app.workoutsRevision) { _, _ in
                Task { await history.reloadIfStale() }
            }
        }
    }

    @ViewBuilder
    private func rows(_ workouts: [Workout]) -> some View {
        if workouts.isEmpty {
            ContentUnavailableView(history.scope.emptyTitle, systemImage: AppTab.verlauf.symbol, description: Text(history.scope.emptyMessage))
        }
        ForEach(workouts) { workout in
            NavigationLink(value: workout) { WorkoutRow(workout: workout) }
        }
        .onDelete { offsets in
            let doomed = offsets.map { workouts[$0] }
            Task { for workout in doomed { await history.delete(workout) } }
        }
        if !history.reachedEnd, !workouts.isEmpty {
            ProgressView()
                .frame(maxWidth: .infinity)
                .task { await history.loadMore() }
        }
    }
}

private extension WorkoutScope {
    var emptyTitle: String {
        switch self {
        case .all: String(localized: "Noch keine Trainings")
        case .strength: String(localized: "Noch kein Krafttraining")
        case .bike: String(localized: "Noch keine Fahrt")
        case .swim: String(localized: "Noch kein Schwimmen")
        }
    }

    var emptyMessage: String {
        switch self {
        case .all: String(localized: "Beendete Krafttrainings, Fahrten und Schwimmeinheiten erscheinen hier.")
        case .strength: String(localized: "Starte ein Training im Kraft-Tab.")
        case .bike: String(localized: "Trag eine Fahrt im Tracking-Tab ein oder verbinde Apple Health.")
        case .swim: String(localized: "Trag Schwimmen im Tracking-Tab ein oder verbinde Apple Health.")
        }
    }
}
