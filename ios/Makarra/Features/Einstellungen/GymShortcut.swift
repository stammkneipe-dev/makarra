import SwiftUI

enum GymPage: String, Identifiable {
    case overview, rename, equipment, weights, exercises

    var id: Self { self }
    static let shortcuts: [Self] = [.equipment, .weights, .exercises]

    var title: LocalizedStringResource {
        switch self {
        case .overview: "Studio bearbeiten"
        case .rename: "Umbenennen"
        case .equipment: "Ausstattung"
        case .weights: "Gewichte"
        case .exercises: "Übungen"
        }
    }

    var symbol: String {
        switch self {
        case .overview: "slider.horizontal.3"
        case .rename: "pencil"
        case .equipment: "dumbbell"
        case .weights: "scalemass"
        case .exercises: "figure.strengthtraining.traditional"
        }
    }

    func summary(_ gym: Gym) -> String {
        if self == .equipment && gym.equipmentDetail.isEmpty && !gym.equipment.isEmpty {
            return gym.equipment.map { String(localized: $0.label) }.joined(separator: " · ")
        }
        return summary(GymDraft(gym: gym))
    }

    func summary(_ draft: GymDraft) -> String {
        switch self {
        case .overview, .rename:
            return draft.trimmedName
        case .equipment:
            let items = draft.orderedDetail
            guard !items.isEmpty else { return String(localized: "Keine Geräte gespeichert") }
            let labels = items.prefix(2).map { String(localized: $0.label) }.joined(separator: " · ")
            return items.count <= 2 ? labels : String(localized: "\(labels) und \(items.count - 2) weitere")
        case .weights:
            let eligible = draft.rangedSelection
            guard !eligible.isEmpty else { return String(localized: "Geräte auswählen") }
            let configured = Set(draft.weights.map(\.equipment)).intersection(eligible).count
            return String(localized: "Mit Gewichtsbereich: \(configured) von \(eligible.count)")
        case .exercises:
            let allowed = draft.rules.allow.count
            let denied = draft.rules.deny.count
            guard allowed + denied > 0 else { return String(localized: "Standard") }
            return String(localized: "\(allowed) erlaubt, \(denied) ausgeblendet")
        }
    }
}

struct GymShortcut<Trailing: View>: View {
    let page: GymPage
    let detail: String
    @ViewBuilder let trailing: Trailing
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            if !typeSize.isAccessibilitySize {
                Image(systemName: page.symbol)
                    .font(.title3)
                    .foregroundStyle(Color.kraftInk)
                    .frame(minWidth: 28)
                    .accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(page.title).font(.headline).foregroundStyle(Color.ink)
                Text(detail).font(.subheadline).foregroundStyle(Color.inkSecondary)
            }
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            if !typeSize.isAccessibilitySize { trailing }
        }
        .padding(.vertical, Theme.Space.unit)
        .frame(minHeight: 44)
        .contentShape(.rect)
    }
}