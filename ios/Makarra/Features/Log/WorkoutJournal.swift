import SwiftUI

struct WorkoutHeading: View {
    let workout: Workout
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack(spacing: Theme.Space.cardGap) {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    WorkoutDiscipline(workout: workout)
                        .labelStyle(.titleAndIcon)
                        .font(.subheadline.bold())
                    Text(workout.performedOn.name())
                        .font(.largeTitle.bold())
                        .foregroundStyle(Color.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                if !typeSize.isAccessibilitySize {
                    Image(.plateMark)
                        .resizable()
                        .scaledToFit()
                        .frame(width: Theme.Size.planMark, height: Theme.Size.planMark)
                        .accessibilityHidden(true)
                }
            }
            if case .strength(let session) = workout, !session.exercises.isEmpty {
                let setCount = session.exercises.reduce(0) { $0 + $1.sets.count }
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                    : AnyLayout(HStackLayout(spacing: Theme.Space.cardPad))
                layout {
                    Text("\(session.exercises.count) Übungen")
                    Text("\(setCount) Sätze")
                }
                .font(.subheadline.weight(.medium).monospacedDigit())
                .foregroundStyle(Color.inkSecondary)
                .accessibilityElement(children: .combine)
            }
        }
        .padding(.vertical, Theme.Space.row)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

struct ExerciseHeading: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            SupersetTitle(
                name: exercise.displayName,
                letter: editor.letter(of: exercise),
                partners: editor.partners(of: exercise)
            )
            .font(.title3.bold())
            .foregroundStyle(Color.ink)
            .accessibilityAddTraits(.isHeader)
            if let notes = exercise.notes, !notes.isEmpty {
                Text(notes).font(.subheadline).foregroundStyle(Color.inkSecondary)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.vertical, Theme.Space.unit)
    }
}

struct LoggedSetLabel: View {
    let label: String
    let warmup: Bool

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            if warmup {
                Image(systemName: "flame")
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityHidden(true)
            }
            Text(label)
        }
        .font(.subheadline.weight(.medium).monospacedDigit())
        .foregroundStyle(Color.inkSecondary)
    }
}

struct ExerciseSection: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise

    var body: some View {
        Section {
            ExerciseHeading(editor: editor, exercise: exercise)
            if exercise.allSets.isEmpty {
                Text("\(0) Sätze").foregroundStyle(Color.inkSecondary)
            }
            ForEach(exercise.allSets) { set in
                LoggedSetRow(exercise: exercise, set: set)
            }
        }
        .listRowBackground(Color.surface)
    }
}

private struct LoggedSetRow: View {
    let exercise: WorkoutExercise
    let set: SetEntry
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .headline) private var loadWidth = 104

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            ViewThatFits(in: .horizontal) {
                if !typeSize.isAccessibilitySize {
                    HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
                        label
                        Spacer(minLength: 0)
                        if !exercise.isTimed && set.cardio == nil {
                            Text("\(set.reps) WH")
                            Text(LogFormat.loadKg(set.weightKg))
                                .frame(minWidth: loadWidth, alignment: .trailing)
                        } else {
                            value
                        }
                    }
                }
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    label
                    value
                }
            }
            .font(.headline.monospacedDigit())
            .foregroundStyle(Color.ink)
            if let effort = LogFormat.effort(set) {
                Text(effort)
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .combine)
    }

    private var label: some View {
        LoggedSetLabel(label: exercise.label(of: set), warmup: set.warmup)
    }

    private var value: some View {
        Text(LogFormat.set(set, timed: exercise.isTimed))
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// A plan exercise the workout has no entry for (#228): muted, no sets. In edit mode it can be
/// added afterwards with the planned sets.
struct NotDoneSection: View {
    let planned: PlanExercise
    let editing: Bool
    let disabled: Bool
    let add: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Section {
            let layout = dynamicTypeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                : AnyLayout(HStackLayout())
            layout {
                ScaledLabel(text: planned.displayName, style: .headline, colorName: "inkSecondary")
                if !dynamicTypeSize.isAccessibilitySize { Spacer() }
                ScaledLabel(text: String(localized: "nicht gemacht"), style: .subheadline, colorName: "inkSecondary")
                    .fixedSize(horizontal: !dynamicTypeSize.isAccessibilitySize, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, Theme.Space.unit)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(planned.displayName)
            .accessibilityValue(Text("nicht gemacht"))
            if editing {
                Button(action: add) { Label("Nachtragen", systemImage: "plus") }
                    .disabled(disabled)
                    .accessibilityHint(Text("Fügt \(planned.displayName) mit den geplanten Sätzen hinzu"))
            }
        }
        .listRowBackground(Color.surface)
    }
}

struct RideSection: View {
    let ride: BikeWorkout

    var body: some View {
        Section {
            WorkoutMetric("Dauer", value: String(localized: "\(ride.durationMin) min"))
            if let km = ride.distanceKm {
                let distance = km.formatted(.number.precision(.fractionLength(0...1)))
                WorkoutMetric("Strecke", value: String(localized: "\(distance) km"))
            }
            if let kcal = ride.kcal {
                WorkoutMetric("Energie", value: String(localized: "\(kcal) kcal"))
            }
        }
        .listRowBackground(Color.surface)
    }
}

struct SwimSection: View {
    let swim: SwimWorkout

    var body: some View {
        Section {
            WorkoutMetric("Dauer", value: String(localized: "\(swim.durationMin) min"))
            if let meters = swim.distanceM {
                WorkoutMetric("Strecke", value: String(localized: "\(meters.formatted()) m"))
            }
            if let pace = LogFormat.pace(durationMin: swim.durationMin, distanceM: swim.distanceM) {
                WorkoutMetric("Pace", value: String(localized: "\(pace) /100 m"))
            }
            WorkoutMetric("Becken", value: swim.poolLengthM.map { String(localized: "\($0) m") } ?? String(localized: "Freiwasser"))
            if let laps = swim.laps { WorkoutMetric("Bahnen", value: laps.formatted()) }
            if let kcal = swim.kcal {
                WorkoutMetric("Energie", value: String(localized: "\(kcal) kcal"))
            }
        }
        .listRowBackground(Color.surface)
    }
}

private struct WorkoutMetric: View {
    let title: LocalizedStringKey
    let value: String
    @Environment(\.dynamicTypeSize) private var typeSize

    init(_ title: LocalizedStringKey, value: String) {
        self.title = title
        self.value = value
    }

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
        layout {
            Text(title).foregroundStyle(Color.inkSecondary)
            if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
            Text(value).font(.title3.bold().monospacedDigit()).foregroundStyle(Color.ink)
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.vertical, Theme.Space.unit)
        .accessibilityElement(children: .combine)
    }
}
