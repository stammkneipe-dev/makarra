import SwiftUI

/// One workout in a list: date, a Kraft or Rad badge, and a short line.
struct WorkoutRow: View {
    let workout: Workout

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(workout.performedOn.description)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .monospacedDigit()
                Badge(workout: workout)
            }
            Text(summary)
                .typeRole(.subhead)
                .foregroundStyle(Color.ink)
                .lineLimit(2)
            Spacer(minLength: 0)
        }
        .padding(.vertical, Theme.Space.unit)
    }

    private var summary: String {
        switch workout {
        case .strength(let strength): LogFormat.strength(strength)
        case .bike(let ride): LogFormat.ride(ride)
        }
    }
}

private struct Badge: View {
    let workout: Workout

    var body: some View {
        let isBike = if case .bike = workout { true } else { false }
        Text(isBike ? "RAD" : "KRAFT")
            .typeRole(.footnote)
            .foregroundStyle(isBike ? Color.rad : Color.kraft)
            .padding(.horizontal, Theme.Space.row)
            .padding(.vertical, 2)
            .background(isBike ? Color.radSoft : Color.kraftSoft, in: RoundedRectangle(cornerRadius: Theme.Radius.chip))
    }
}

/// The sets of a strength workout, or the numbers of a ride.
struct WorkoutDetail: View {
    let workout: Workout

    var body: some View {
        List {
            switch workout {
            case .strength(let strength):
                if let notes = strength.notes {
                    Section { Text(notes).typeRole(.body) }.listRowBackground(Color.surface)
                }
                ForEach(strength.exercises) { exercise in
                    Section(exercise.exerciseName) {
                        ForEach(exercise.sets) { set in
                            HStack {
                                Text("Satz \(set.setNumber)").typeRole(.caption).foregroundStyle(Color.inkTertiary)
                                Spacer()
                                Text("\(set.reps) × \(LogFormat.kg(set.weightKg))").typeRole(.body).monospacedDigit()
                            }
                        }
                    }
                    .listRowBackground(Color.surface)
                }
            case .bike(let ride):
                Section {
                    LabeledContent("Dauer", value: "\(ride.durationMin) min")
                    if let km = ride.distanceKm { LabeledContent("Strecke", value: LogFormat.kg(km).replacingOccurrences(of: " kg", with: " km")) }
                    if let kcal = ride.kcal { LabeledContent("Energie", value: "\(kcal) kcal") }
                    if let notes = ride.notes { Text(notes) }
                }
                .listRowBackground(Color.surface)
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle(workout.performedOn.description)
        .navigationBarTitleDisplayMode(.inline)
    }
}

extension View {
    func logErrorAlert(_ error: APIError?, clear: @escaping () -> Void) -> some View {
        alert("Fehler", isPresented: Binding(get: { error != nil }, set: { if !$0 { clear() } }), presenting: error) { _ in
            Button("OK", role: .cancel) {}
        } message: { error in
            Text(error.userMessage)
        }
    }
}

extension Workout: Hashable {
    func hash(into hasher: inout Hasher) {
        hasher.combine(id)
    }
}

extension CalendarDate {
    /// The Monday of this date's ISO week.
    var isoWeekStart: CalendarDate {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        guard let date = calendar.date(from: DateComponents(year: year, month: month, day: day)) else { return self }
        let weekday = calendar.component(.weekday, from: date)
        return adding(days: -((weekday + 5) % 7)) ?? self
    }
}
