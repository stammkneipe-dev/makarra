import SwiftUI

/// The Fortschritt tab: the existing statistics, the whole training history and the body
/// trackers, chosen with a native segmented picker. Every old data kind keeps its owner.
struct ProgressTab: View {
    let app: LoginState
    @Binding var section: ProgressSection
    let profile: ProfileModel
    let openProfile: () -> Void

    @State private var stats: KraftStatsModel
    @State private var path = NavigationPath()

    init(app: LoginState, section: Binding<ProgressSection>, profile: ProfileModel, openProfile: @escaping () -> Void) {
        self.app = app
        _section = section
        self.profile = profile
        self.openProfile = openProfile
        _stats = State(initialValue: KraftStatsModel(app: app))
    }

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                switch section {
                case .overview: ProgressOverview(stats: stats)
                case .history: VerlaufView(app: app)
                case .body: TrackingView(app: app)
                }
            }
            .background(Color.paper)
            .navigationTitle(AppTab.fortschritt.title)
            .toolbarTitleDisplayMode(.inlineLarge)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    ProfileButton(initials: profile.initials, open: openProfile)
                }
            }
            .safeAreaBar(edge: .top) {
                Picker("Bereich", selection: $section) {
                    ForEach(ProgressSection.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, Theme.Space.edge)
                .padding(.bottom, Theme.Space.row)
            }
            // One destination per type for all three pages; the lists reload on the app's
            // workouts revision after an edit in the detail.
            .navigationDestination(for: Workout.self) { workout in
                WorkoutDetail(workout: workout, app: app) {}
            }
            .navigationDestination(for: ExerciseProgress.self) { progress in
                ExerciseProgressDetail(app: stats.app, progress: progress)
            }
            .navigationDestination(for: MuscleDetailRoute.self) { route in
                MuscleVolumeDetail(model: stats.muscles, muscle: route.muscle)
            }
        }
    }
}

private struct ProgressOverview: View {
    let stats: KraftStatsModel
    /// The 250 ms rule lives at the screen root: a row of the List may be rebuilt before its wait.
    @State private var skeleton = SkeletonDelay()

    var body: some View {
        List {
            if stats.isLoading {
                if skeleton.shown {
                    ProgressSkeleton()
                        .listRowBackground(Color.surface)
                }
            } else {
                KraftWeekSection(stats: stats)
                KraftStatsSections(stats: stats)
            }
        }
        .contentMargins(.top, Theme.Space.cardGap, for: .scrollContent)
        .listSectionSpacing(Theme.Space.cardPad)
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .task { await stats.load() }
        .task(id: stats.isLoading) { await skeleton.wait(isLoading: stats.isLoading) }
        .refreshable { await stats.load() }
    }
}
