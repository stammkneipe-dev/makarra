import SwiftUI

/// One toggle chip per weekday, shared by the planning sheet and the Trainingsplan start sheet.
struct WeekdayChips: View {
    @Binding var selected: Set<Weekday>

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            ForEach(Weekday.allCases) { day in
                let on = selected.contains(day)
                Button {
                    if on { selected.remove(day) } else { selected.insert(day) }
                } label: {
                    // One line per chip; "Mo" otherwise breaks after its wide first letter.
                    Text(day.short)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .tint(on ? Color.kraftInk : Color.inkTertiary)
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("weekday-\(day.rawValue)")
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
}
