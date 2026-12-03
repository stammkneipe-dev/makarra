import SwiftUI

/// Shown while a stored token is checked on launch: the grey plate on paper, matching the system
/// launch screen, with a spinner only if the check takes longer than a moment.
struct LaunchView: View {
    @State private var showsSpinner = false

    var body: some View {
        VStack(spacing: Theme.Space.section) {
            Image(.plateMark)
                .resizable()
                .interpolation(.high)
                .aspectRatio(contentMode: .fit)
                .frame(width: 96, height: 96)
                .accessibilityHidden(true)
            ProgressView()
                .opacity(showsSpinner ? 1 : 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.paper)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "\(AppName.current) wird geladen"))
        .task {
            // A fast check never shows the spinner; a slow network does after 0.6 s.
            try? await Task.sleep(for: .milliseconds(600))
            showsSpinner = true
        }
    }
}
