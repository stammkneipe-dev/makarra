import SwiftUI

/// One line above the tabs while the screen shows cached data (issue #203). Read-only: the data
/// refreshes by itself once the server is reachable again.
struct OfflineBanner: View {
    let session: LoginState

    var body: some View {
        if let notice = session.offlineNotice {
            HStack(spacing: Theme.Space.row) {
                Image(systemName: "wifi.slash")
                    .accessibilityHidden(true)
                Text(notice)
                    .typeRole(.caption)
                    .accessibilityIdentifier("offline-banner")
                Spacer(minLength: 0)
            }
            .foregroundStyle(Color.inkSecondary)
            .padding(.horizontal, Theme.Space.edge)
            .padding(.vertical, Theme.Space.row)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.surface)
            .overlay(alignment: .bottom) {
                Rectangle()
                    .fill(Color.hairline)
                    .frame(height: Theme.Size.cardStroke)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("offline-banner-row")
        }
    }
}
