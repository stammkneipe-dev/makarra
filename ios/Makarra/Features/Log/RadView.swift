import SwiftUI

/// The Rad tab: this week's rides and minutes, the ride list, and "Neue Fahrt".
struct RadView: View {
    @State private var history: WorkoutHistory
    @State private var adding = false
    @State private var healthConnected: Bool
    private let health: HealthSync
    private let app: LoginState

    init(app: LoginState) {
        self.app = app
        let health = HealthSync(app: app)
        _history = State(initialValue: WorkoutHistory(app: app, scope: .bike))
        _healthConnected = State(initialValue: health.isConnected(.workouts))
        self.health = health
    }

    var body: some View {
        NavigationStack {
            List {
                if health.isAvailable, !healthConnected {
                    HealthConnectRow(text: "Fahrten aus Zwift und anderen Apps übernehmen, Krafttrainings in Health eintragen") {
                        healthConnected = await health.connect(.workouts)
                        await refresh()
                    }
                }
                if let today = CalendarDate.today(now: Date()) {
                    let weekStart = today.isoWeekStart
                    let rides = history.rides
                    Section {
                        WeekRideMetrics(rides: rides, weekStart: weekStart)
                            .padding(.vertical, Theme.Space.row)
                    }
                    .listRowBackground(Color.surface)
                }
                Section("Fahrten") {
                    if history.rides.isEmpty, !history.loading {
                        ContentUnavailableView {
                            Label("Noch keine Fahrt", systemImage: "bicycle")
                        } description: {
                            Text("Trag deine erste Fahrt ein.")
                        } actions: {
                            Button("Neue Fahrt", systemImage: "bicycle") { adding = true }
                                .buttonStyle(.glassProminent)
                                .tint(Color.rad)
                        }
                    }
                    ForEach(history.rides) { ride in
                        NavigationLink(value: Workout.bike(ride)) {
                            WorkoutRow(workout: .bike(ride))
                        }
                    }
                    .onDelete { offsets in
                        let doomed = offsets.map { history.rides[$0] }
                        Task { for ride in doomed { await history.delete(.bike(ride)) } }
                    }
                    if !history.reachedEnd, !history.rides.isEmpty {
                        ProgressView()
                            .task { await history.loadMore() }
                    }
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.rad.title)
            .navigationDestination(for: Workout.self) { WorkoutDetail(workout: $0, app: app) { await history.reload() } }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Neue Fahrt", systemImage: "bicycle") { adding = true }
                }
            }
            .task { if history.workouts.isEmpty { await refresh() } }
            .refreshable { await refresh() }
            .sheet(isPresented: $adding) {
                NewRideSheet(app: history) { await history.reload() }
            }
            .logErrorAlert(history.error) { history.clearError() }
        }
    }

    /// Imports new Health rides first, so they are in the list that loads next.
    private func refresh() async {
        healthConnected = health.isConnected(.workouts)
        do {
            try await health.importRides()
        } catch {
            history.report(error)
        }
        await history.reload()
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
            Metric(value: "\(rides.filter { $0.performedOn >= weekStart }.count)", label: "Fahrten diese Woche")
            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: Theme.Space.cardGap) }
            Metric(value: "\(LogFormat.rideMinutes(rides, weekStart: weekStart))", label: "Minuten diese Woche")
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
                .foregroundStyle(Color.rad)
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
    @State private var failure: APIError?
    @State private var requestID = "app-" + UUID().uuidString.lowercased()

    var body: some View {
        NavigationStack {
            Form {
                DatePicker("Datum", selection: $date, in: ...Date(), displayedComponents: .date)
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
                    Text(failure.userMessage).typeRole(.footnote).foregroundStyle(Color.danger)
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
        saving = true
        defer { saving = false }
        let km: Double? = switch WeightInput.parse(distance) {
        case .value(let value): value
        case .empty, .invalid: nil
        }
        let ride = NewWorkout.bike(
            clientRequestID: requestID,
            performedOn: day,
            notes: notes.isEmpty ? nil : notes,
            durationMin: minutes,
            distanceKm: km,
            kcal: Int(kcal)
        )
        failure = await app.create(ride)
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
