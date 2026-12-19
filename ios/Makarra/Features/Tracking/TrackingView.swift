import SwiftUI

/// The Tracking tab: one page per `Tracker`, picked with a segmented control, and one add menu.
struct TrackingView: View {
    @SceneStorage("tracking.tracker") private var tracker = Tracker.initial
    /// The tracker whose add sheet is open.
    @State private var adding: Tracker?
    // Owned here, so switching pages keeps what each one loaded.
    @State private var weight: WeightModel
    @State private var measurements: MeasurementModel
    @State private var rides: WorkoutHistory
    @State private var swims: WorkoutHistory
    private let health: HealthSync
    private let router = IntentRouter.shared
    private let app: LoginState

    init(app: LoginState) {
        self.app = app
        let health = HealthSync(app: app)
        self.health = health
        _weight = State(initialValue: WeightModel(app: app, health: health))
        _measurements = State(initialValue: MeasurementModel(app: app))
        _rides = State(initialValue: WorkoutHistory(app: app, scope: .bike))
        _swims = State(initialValue: WorkoutHistory(app: app, scope: .swim))
    }

    var body: some View {
        NavigationStack {
            page
                .navigationTitle(AppTab.tracking.title)
                // On the stack, not on a page, which leaves the hierarchy when the picker switches.
                .navigationDestination(for: Workout.self) { workout in
                    WorkoutDetail(workout: workout, app: app) {
                        if case .swim = workout { await swims.reload() } else { await rides.reload() }
                    }
                }
                .safeAreaBar(edge: .top) {
                    Picker("Tracker", selection: $tracker) {
                        ForEach(Tracker.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal, Theme.Space.edge)
                    .padding(.bottom, Theme.Space.row)
                }
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("Eintragen", systemImage: "plus") {
                            ForEach(Tracker.addOrder(current: tracker)) { item in
                                Button(item.addLabel, systemImage: item.symbol) { add(item) }
                            }
                        } primaryAction: {
                            add(tracker)
                        }
                    }
                }
        }
        .onChange(of: router.pending, initial: true) { _, request in
            guard case .addEntry(let requested) = request else { return }
            router.pending = nil
            add(requested)
        }
        .onChange(of: app.workoutsRevision) { _, _ in
            Task {
                await rides.reloadIfStale()
                await swims.reloadIfStale()
            }
        }
    }

    @ViewBuilder
    private var page: some View {
        switch tracker {
        case .weight: WeightTrackerPage(weight: weight, adding: addingBinding(.weight))
        case .measurements: MeasurementTrackerPage(measurements: measurements, adding: addingBinding(.measurements))
        case .bike: BikeTrackerPage(history: rides, health: health, app: app, adding: addingBinding(.bike))
        case .swim: SwimTrackerPage(history: swims, health: health, app: app, adding: addingBinding(.swim))
        }
    }

    /// Shows the tracker's page first, so its sheet opens over the list it adds to.
    private func add(_ item: Tracker) {
        tracker = item
        adding = item
    }

    private func addingBinding(_ item: Tracker) -> Binding<Bool> {
        Binding { adding == item } set: { adding = $0 ? item : nil }
    }
}

/// The empty list of a tracker, with its add action as a compact pill.
struct TrackerEmptyState: View {
    let tracker: Tracker
    let title: String
    let message: String
    let add: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label(title, systemImage: tracker.symbol)
        } description: {
            Text(message)
        } actions: {
            Button(tracker.addLabel, systemImage: tracker.symbol, action: add)
                // Inside a list row a Label gets the row's icon column and the button its full
                // width, which pushes the icon off-center.
                .labelStyle(.titleAndIcon)
                .buttonSizing(.fitted)
                .buttonStyle(.glassProminent)
                .tint(tracker.fill)
        }
    }
}
