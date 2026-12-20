import SwiftUI

struct CoachProposal: View {
    let card: CoachCard
    let disabled: Bool
    let error: String?
    let decide: (CoachCard, Bool) -> Void
    @State private var expanded = false

    /// Keep a full week from scrolling the reply off screen. Confirm only below the full summary.
    private var preview: Bool {
        !expanded && (card.summary.count > 240 || card.summary.split(separator: "\n").count > 6)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Vorschlag", systemImage: card.destructive ? "exclamationmark.triangle" : "list.clipboard")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(card.destructive ? Color.danger : Color.kraftInk)
            if preview {
                Text(verbatim: card.summary).lineLimit(3)
                Button("Vorschlag ansehen", systemImage: "chevron.down") { expanded = true }
                    .foregroundStyle(Color.kraftInk)
                    .frame(minHeight: 44)
            } else {
                CoachSummary(summary: card.summary)
                if let error {
                    Label(error, systemImage: "exclamationmark.circle").font(.callout).foregroundStyle(Color.danger)
                }
                Divider()
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 16) { actions }.fixedSize(horizontal: true, vertical: false)
                    VStack(alignment: .leading, spacing: 8) { actions }
                }
                .disabled(disabled)
            }
        }
        .foregroundStyle(Color.ink)
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.surface, in: .rect(cornerRadius: 20))
        .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(Color.hairline) }
    }

    @ViewBuilder private var actions: some View {
        Button(role: card.destructive ? .destructive : nil) { decide(card, true) } label: {
            card.title
                .foregroundStyle(card.destructive ? Color.paper : Color.white)
                .font(.body.weight(.semibold))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.vertical, 4)
        }
        .buttonStyle(.borderedProminent)
        .tint(card.destructive ? Color.danger : Color.kraftFill)
        Button("Verwerfen") { decide(card, false) }
            .foregroundStyle(Color.inkSecondary)
            .frame(minHeight: 44)
    }
}

private struct CoachSummary: View {
    let summary: String

    var body: some View {
        let parts = summary.split(separator: "\n", maxSplits: 1)
        VStack(alignment: .leading, spacing: 8) {
            if let title = parts.first {
                Text(verbatim: String(title)).font(.headline)
            }
            if let details = parts.dropFirst().first {
                Text(verbatim: details.trimmingCharacters(in: .newlines))
                    .font(.callout)
                    .monospacedDigit()
                    .lineSpacing(5)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .foregroundStyle(Color.ink)
        .textSelection(.enabled)
    }
}

struct CoachReceiptRow: View {
    let summary: String
    let decision: CoachDecision

    var body: some View {
        DisclosureGroup {
            CoachSummary(summary: summary).padding(.top, 8)
        } label: {
            Group {
                switch decision {
                case .saved: Label("Änderung gespeichert", systemImage: "checkmark.circle.fill")
                case .replaced: Label("Vorschlag ersetzt", systemImage: "arrow.triangle.2.circlepath")
                case .dismissed: Label("Vorschlag verworfen", systemImage: "xmark.circle")
                case .expired: Label("Dieser Vorschlag ist nicht mehr aktuell.", systemImage: "clock")
                }
            }
            .font(.subheadline.weight(.medium))
            .foregroundStyle(decision == .saved ? Color.radInk : Color.inkSecondary)
        }
        .padding(12)
        .background(Color.surface, in: .rect(cornerRadius: 16))
    }
}
