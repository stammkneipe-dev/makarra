import SwiftUI
import UIKit

/// First launch: get a token on the website, paste it here. Plan section 2, option (b).
struct TokenEntryView: View {
    let session: LoginState
    @State private var pasted = ""
    @State private var failure: LoginState.PasteFailure?
    @State private var checking = false

    private static let website = URL(string: "https://makarra.stammkneipe.dev")

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("Melde dich auf der Website an, tippe auf „Token anlegen\" und kopiere den Token.")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                    if let website = Self.website {
                        Link("Website öffnen", destination: website)
                    }
                }

                Section("API-Token") {
                    TextField("ft_…", text: $pasted, axis: .vertical)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.body.monospaced())
                        .accessibilityLabel("API-Token")
                    Button("Aus Zwischenablage einfügen") {
                        pasted = UIPasteboard.general.string ?? ""
                    }
                    if let failure {
                        Text(failure.userMessage)
                            .typeRole(.footnote)
                            .foregroundStyle(Color.danger)
                    }
                }

                Section {
                    Button {
                        Task { await submit() }
                    } label: {
                        if checking {
                            ProgressView()
                        } else {
                            Text("Anmelden")
                        }
                    }
                    .disabled(checking || pasted.isEmpty)
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppName.current)
        }
    }

    private func submit() async {
        checking = true
        failure = await session.signIn(pasted: pasted)
        checking = false
        if failure == nil { pasted = "" }
    }
}
