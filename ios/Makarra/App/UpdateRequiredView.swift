import SwiftUI

/// The blocking 426 screen (ADR-027). It has no dismiss and no sign-out: the token, the outbox, and
/// the draft stay, and the next launch after an update continues where this one stopped.
struct UpdateRequiredView: View {
    let update: LoginState.UpdateRequired

    var body: some View {
        VStack(spacing: Theme.Space.section) {
            Image(.plateMark)
                .resizable()
                .interpolation(.high)
                .aspectRatio(contentMode: .fit)
                .frame(width: 96, height: 96)
                .accessibilityHidden(true)
            VStack(spacing: Theme.Space.row) {
                Text("Bitte aktualisieren")
                    .typeRole(.sectionHead)
                    .foregroundStyle(Color.ink)
                Text("Diese Version von \(AppName.current) wird nicht mehr unterstützt.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .multilineTextAlignment(.center)
                Text(update.message)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .multilineTextAlignment(.center)
            }
            if let storeURL = update.storeURL {
                Link("Jetzt aktualisieren", destination: storeURL)
                    .buttonStyle(.glassProminent)
                    .tint(Color.kraftFill)
            }
        }
        .padding(Theme.Space.edge)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.paper)
    }
}
