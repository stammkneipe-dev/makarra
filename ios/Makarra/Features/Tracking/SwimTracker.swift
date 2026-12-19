import SwiftUI

/// The Schwimmen page of the Tracking tab (ADR-017), laid out like Rad: this week's swims, minutes,
/// and meters, the swim list, and "Schwimmen eintragen".
struct SwimTrackerPage: View {
    let history: WorkoutHistory
    let health: HealthSync
    let app: LoginState
    @Binding var adding: Bool
    @State private var healthConnected: Bool

    init(history: WorkoutHistory, health: HealthSync, app: LoginState, adding: Binding<Bool>) {
        self.history = history
        self.health = health
        self.app = app
        _adding = adding
        _healthConnected = State(initialValue: health.isConnected(.workouts))
    }

    var body: some View {
        List {
            if health.isAvailable, !healthConnected {
                HealthConnectRow(text: HealthPermissionCopy.workouts) {
                    healthConnected = await health.connect(.workouts)
                    await refresh()
                }
            }
            if let today = CalendarDate.today(now: Date()), let swims = weekSwims {
                Section {
                    WeekSwimMetrics(swims: swims, weekStart: today.isoWeekStart)
                        .padding(.vertical, Theme.Space.row)
                        .loadingPlaceholder(history.content == .loading)
                }
                .listRowBackground(Color.surface)
            }
            Section("Schwimmen") {
                switch history.content {
                case .loading:
                    ForEach(PlaceholderData.swims) { WorkoutRow(workout: .swim($0)).loadingPlaceholder() }
                case .failed(let error):
                    LoadFailedView(error: error) { await refresh() }
                case .loaded(let workouts):
                    swimRows(workouts.swims)
                }
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .task {
            if history.content.value == nil { await refresh() } else { await history.reloadIfStale() }
        }
        .refreshable { await refresh() }
        .sheet(isPresented: $adding) {
            NewSwimSheet(app: history) { await history.reload() }
        }
        .logErrorAlert(history.error) { history.clearError() }
    }

    /// Sample swims under the placeholder while loading; none after a failed first load.
    private var weekSwims: [SwimWorkout]? {
        switch history.content {
        case .loading: PlaceholderData.swims
        case .loaded(let workouts): workouts.swims
        case .failed: nil
        }
    }

    @ViewBuilder
    private func swimRows(_ swims: [SwimWorkout]) -> some View {
        if swims.isEmpty {
            TrackerEmptyState(tracker: .swim, title: String(localized: "Noch kein Schwimmen"), message: String(localized: "Trag deine erste Einheit ein.")) {
                adding = true
            }
        }
        ForEach(swims) { swim in
            NavigationLink(value: Workout.swim(swim)) {
                WorkoutRow(workout: .swim(swim))
            }
        }
        .onDelete { offsets in
            let doomed = offsets.map { swims[$0] }
            Task { for swim in doomed { await history.delete(.swim(swim)) } }
        }
        if !history.reachedEnd, !swims.isEmpty {
            ProgressView()
                .task { await history.loadMore() }
        }
    }

    /// Shows the server's swims first, then imports new Health swims and reloads only if some came in.
    private func refresh() async {
        healthConnected = health.isConnected(.workouts)
        await history.reload()
        do {
            if try await health.importSwims() > 0 { await history.reload() }
        } catch {
            history.report(error)
        }
    }
}

/// Swims, minutes, and meters side by side; stacked at accessibility sizes.
private struct WeekSwimMetrics: View {
    let swims: [SwimWorkout]
    let weekStart: CalendarDate
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let totals = LogFormat.swimTotals(swims, weekStart: weekStart)
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.cardGap))
            : AnyLayout(HStackLayout(alignment: .top))
        layout {
            SwimMetric(value: "\(swims.filter { $0.performedOn >= weekStart }.count)", label: String(localized: "Einheiten diese Woche"))
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.cardGap) }
            SwimMetric(value: "\(totals.minutes)", label: String(localized: "Minuten"))
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.cardGap) }
            SwimMetric(value: totals.meters.formatted(), label: String(localized: "Meter"))
        }
    }
}

private struct SwimMetric: View {
    let value: String
    let label: String

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(value)
                .typeRole(.metric)
                .foregroundStyle(Color.wasser)
                .contentTransition(.numericText())
            Text(label)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Where a swim from the sheet took place; the pool length goes to the API, open water is nil.
enum SwimPool: Int, CaseIterable, Identifiable {
    case short = 25
    case long = 50
    case openWater = 0

    var id: Self { self }

    var title: String {
        switch self {
        case .short: "25 m"
        case .long: "50 m"
        case .openWater: String(localized: "Freiwasser")
        }
    }

    var lengthM: Int? { self == .openWater ? nil : rawValue }
}

/// "Schwimmen eintragen": date, minutes, optional meters, pool 25 m (default), 50 m or open water,
/// kcal, notes. The pace shows as soon as minutes and meters are there.
private struct NewSwimSheet: View {
    let app: WorkoutHistory
    let saved: () async -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var date = Date()
    @State private var minutes = 40
    @State private var meters = ""
    @State private var pool = SwimPool.short
    @State private var kcal = ""
    @State private var notes = ""
    @State private var saving = false
    @State private var failure: String?
    @State private var requestID = "app-" + UUID().uuidString.lowercased()

    var body: some View {
        NavigationStack {
            Form {
                DatePicker("Datum", selection: $date, in: ...Date(), displayedComponents: .date)
                    .environment(\.timeZone, CalendarDate.berlin)
                Stepper(value: $minutes, in: 1...600, step: 5) {
                    LabeledContent("Dauer", value: "\(minutes) min")
                }
                LabeledContent("Strecke") {
                    TextField("m", text: $meters).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                }
                Picker("Becken", selection: $pool) {
                    ForEach(SwimPool.allCases) { Text($0.title).tag($0) }
                }
                if let pace = LogFormat.pace(durationMin: minutes, distanceM: TrackerInput.meters(meters).value) {
                    LabeledContent("Pace", value: pace + " /100 m")
                }
                LabeledContent("Energie") {
                    TextField("kcal", text: $kcal).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                }
                TextField("Notiz", text: $notes, axis: .vertical)
                if let failure {
                    Text(failure).typeRole(.footnote).foregroundStyle(Color.danger)
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Schwimmen eintragen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Sichern", systemImage: "checkmark", role: .confirm) { Task { await save() } }.disabled(saving)
                }
            }
        }
    }

    private func save() async {
        guard let day = CalendarDate.today(now: date) else { return }
        let distanceM: Int?
        switch TrackerInput.meters(meters) {
        case .empty: distanceM = nil
        case .value(let value): distanceM = value
        case .invalid:
            failure = String(localized: "Strecke: ganze Zahl von 0 bis 100 000 m, oder leer.")
            return
        }
        let energy: Int?
        switch TrackerInput.kcal(kcal) {
        case .empty: energy = nil
        case .value(let value): energy = value
        case .invalid:
            failure = String(localized: "Energie: ganze Zahl von 0 bis 10 000 kcal, oder leer.")
            return
        }
        saving = true
        defer { saving = false }
        let swim = NewWorkout.swim(
            clientRequestID: requestID,
            performedOn: day,
            notes: notes.isEmpty ? nil : notes,
            durationMin: minutes,
            distanceM: distanceM,
            poolLengthM: pool.lengthM,
            kcal: energy
        )
        failure = await app.create(swim)?.userMessage
        if failure == nil {
            await saved()
            dismiss()
        }
    }
}
