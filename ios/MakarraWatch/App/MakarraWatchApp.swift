import SwiftUI

@main
struct MakarraWatchApp: App {
    var body: some Scene {
        WindowGroup {
            StartOnPhoneView()
        }
    }
}

/// Placeholder until the watch mirrors a running workout (issue #69, phase 2b).
struct StartOnPhoneView: View {
    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: "iphone")
                .font(.title2)
                .foregroundStyle(Color.kraft)
                .accessibilityHidden(true)
            Text("Starte das Training auf dem iPhone.")
                .font(.headline)
                .multilineTextAlignment(.center)
        }
        .padding()
        // watchOS is always dark and the system clock draws white: a paper background would hide it.
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
