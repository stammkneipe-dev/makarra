import SwiftUI

/// The Verlauf tab: every workout, newest first, with an Alle/Kraft/Rad filter and paging.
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
                    if history.workouts.isEmpty, !history.loading {
                        ContentUnavailableView(history.scope.emptyTitle, systemImage: AppTab.verlauf.symbol, description: Text(history.scope.emptyMessage))
                    }
                    ForEach(history.workouts) { workout in
                        NavigationLink(value: workout) { WorkoutRow(workout: workout) }
                    }
                    .onDelete { offsets in
                        let doomed = offsets.map { history.workouts[$0] }
                        Task { for workout in doomed { await history.delete(workout) } }
                    }
                    if !history.reachedEnd, !history.workouts.isEmpty {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                            .task { await history.loadMore() }
                    }
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.verlauf.title)
            .navigationDestination(for: Workout.self) { WorkoutDetail(workout: $0, app: app) { await history.reload() } }
            .task { if history.workouts.isEmpty { await history.reload() } }
            .refreshable { await history.reload() }
            .logErrorAlert(history.error) { history.clearError() }
            .onChange(of: scope) { _, next in
                Task { await history.reload(scope: next) }
            }
        }
    }
}

private extension WorkoutScope {
    var emptyTitle: String {
        switch self {
        case .all: "Noch keine Trainings"
        case .strength: "Noch kein Krafttraining"
        case .bike: "Noch keine Fahrt"
        }
    }

    var emptyMessage: String {
        switch self {
        case .all: "Beendete Krafttrainings und Fahrten erscheinen hier."
        case .strength: "Starte ein Training im Kraft-Tab."
        case .bike: "Trag eine Fahrt im Tracking-Tab ein oder verbinde Apple Health."
        }
    }
}
