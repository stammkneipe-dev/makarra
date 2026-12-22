import SwiftUI

/// The Rad page of the Tracking tab: this week's rides and minutes, the ride list, and "Neue Fahrt".
struct BikeTrackerPage: View {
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
            if let today = CalendarDate.today(now: Date()), let rides = weekRides {
                Section {
                    WeekRideMetrics(rides: rides, weekStart: today.isoWeekStart)
                        .padding(.vertical, Theme.Space.row)
                        .loadingPlaceholder(history.content == .loading)
                }
                .listRowBackground(Color.surface)
            }
            Section("Fahrten") {
                switch history.content {
                case .loading:
                    ForEach(PlaceholderData.rides) { WorkoutRow(workout: .bike($0)).loadingPlaceholder() }
                case .failed(let error):
                    LoadFailedView(error: error) { await refresh() }
                case .loaded(let workouts):
                    rideRows(workouts.rides)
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
            NewRideSheet(app: history) { await history.reload() }
        }
        .logErrorAlert(history.error) { history.clearError() }
    }

    /// Sample rides under the placeholder while loading; none after a failed first load.
    private var weekRides: [BikeWorkout]? {
        switch history.content {
        case .loading: PlaceholderData.rides
        case .loaded(let workouts): workouts.rides
        case .failed: nil
        }
    }

    @ViewBuilder
    private func rideRows(_ rides: [BikeWorkout]) -> some View {
        if rides.isEmpty {
            TrackerEmptyState(tracker: .bike, title: String(localized: "Noch keine Fahrt"), message: String(localized: "Trag deine erste Fahrt ein.")) {
                adding = true
            }
        }
        ForEach(rides) { ride in
            NavigationLink(value: Workout.bike(ride)) {
                WorkoutRow(workout: .bike(ride))
            }
        }
        .onDelete { offsets in
            let doomed = offsets.map { rides[$0] }
            Task { for ride in doomed { await history.delete(.bike(ride)) } }
        }
        if !history.reachedEnd, !rides.isEmpty {
            ProgressView()
                .task { await history.loadMore() }
        }
    }

    /// Shows the server's rides first, then imports new Health rides and reloads only if some came
    /// in, so a slow Health query never holds back the list.
    private func refresh() async {
        healthConnected = health.isConnected(.workouts)
        await history.reload()
        do {
            if try await health.importRides() > 0 { await history.reload() }
        } catch {
            history.report(error)
        }
        await WidgetSync(app: app).refresh()
    }
}

/// Rides and minutes side by side; stacked at accessibility sizes, where two columns split words.
private struct WeekRideMetrics: View {
    let rides: [BikeWorkout]
    let weekStart: CalendarDate
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.cardGap))
            : AnyLayout(HStackLayout(alignment: .top))
        layout {
            Metric(value: "\(rides.filter { $0.performedOn >= weekStart }.count)", label: String(localized: "Fahrten diese Woche"))
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.cardGap) }
            Metric(value: "\(LogFormat.rideMinutes(rides, weekStart: weekStart))", label: String(localized: "Minuten diese Woche"))
        }
    }
}

private struct Metric: View {
    let value: String
    let label: String

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(value)
                .typeRole(.metric)
                .foregroundStyle(Color.radInk)
                .contentTransition(.numericText())
            Text(label)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }
}

/// "Neue Fahrt": date, minutes, optional km and kcal, notes.
private struct NewRideSheet: View {
    let app: WorkoutHistory
    let saved: () async -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var date = Date()
    @State private var minutes = 45
    @State private var distance = ""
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
                    TextField("km", text: $distance).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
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
            .navigationTitle("Neue Fahrt")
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
        let km: Double?
        switch TrackerInput.kilometers(distance) {
        case .empty: km = nil
        case .value(let value): km = value
        case .invalid:
            failure = String(localized: "Strecke: Zahl von 0 bis 500 km, oder leer.")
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
        let ride = NewWorkout.bike(
            clientRequestID: requestID,
            performedOn: day,
            notes: notes.isEmpty ? nil : notes,
            durationMin: minutes,
            distanceKm: km,
            kcal: energy
        )
        failure = await app.create(ride)?.userMessage
        if failure == nil {
            await saved()
            dismiss()
        }
    }
}

extension WorkoutHistory {
    /// Creates a workout; the caller's `client_request_id` makes a retry safe.
    func create(_ workout: NewWorkout) async -> APIError? {
        let endpoint: Endpoint<Workout>
        do {
            endpoint = try .createSession(workout)
        } catch {
            return .invalidRequest(error.detail)
        }
        do {
            _ = try await appSend(endpoint)
            return nil
        } catch {
            return error
        }
    }
}
