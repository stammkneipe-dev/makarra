import SwiftUI

/// The Verlauf tab: every workout, newest first, with an Alle/Kraft/Rad filter and paging.
struct VerlaufView: View {
    @State private var history: WorkoutHistory
    private let app: LoginState

    init(app: LoginState) {
        self.app = app
        _history = State(initialValue: WorkoutHistory(app: app))
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Filter", selection: scope) {
                        ForEach(WorkoutScope.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }
                .listRowBackground(Color.clear)
                Section {
                    if history.workouts.isEmpty, !history.loading {
                        Text("Noch nichts geloggt")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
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
        }
    }

    private var scope: Binding<WorkoutScope> {
        Binding(get: { history.scope }, set: { next in Task { await history.reload(scope: next) } })
    }
}
