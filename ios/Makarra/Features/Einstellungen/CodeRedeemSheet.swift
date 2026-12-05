import SwiftUI

/// The "Code einlösen" sheet: one field, "Einlösen", then the link or the added program.
struct CodeRedeemSheet: View {
    @State private var model: CodeRedeemModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @FocusState private var focused: Bool

    init(app: LoginState) {
        _model = State(initialValue: CodeRedeemModel(app: app))
    }

    var body: some View {
        NavigationStack {
            Form {
                switch model.phase {
                case .redeemed(let redemption):
                    result(redemption)
                case .editing, .redeeming, .failed:
                    entry
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Code einlösen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Schließen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
        }
        .onChange(of: model.phase) { _, phase in
            if case .redeemed(.program) = phase { IntentRouter.shared.programsChanged += 1 }
        }
    }

    private var entry: some View {
        Section {
            TextField("Code", text: $model.code)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .keyboardType(.asciiCapable)
                .submitLabel(.go)
                .focused($focused)
                .onSubmit { Task { await model.redeem() } }
                .onChange(of: model.code) { model.edit() }
                .onAppear { focused = true }
            Button {
                Task { await model.redeem() }
            } label: {
                if model.phase == .redeeming {
                    ProgressView()
                } else {
                    Text("Einlösen")
                }
            }
            .disabled(!model.canRedeem)
        } footer: {
            if case .failed(let message) = model.phase {
                Text(message)
                    .foregroundStyle(Color.danger)
            } else {
                Text("Codes öffnen einen Link oder fügen ein Trainingsprogramm hinzu.")
            }
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private func result(_ redemption: CodeRedemption) -> some View {
        switch redemption {
        case .link(let url, let label):
            Section {
                LabeledContent(label, value: url.host() ?? url.absoluteString)
                Button("Öffnen") {
                    openURL(url)
                    dismiss()
                }
            }
            .listRowBackground(Color.surface)
        case .program(let id, let title, let label):
            Section {
                Text("Programm hinzugefügt: \(title)")
                Button("Ansehen") {
                    IntentRouter.shared.pending = .showProgram(id: id)
                    dismiss()
                }
            } footer: {
                Text(label)
            }
            .listRowBackground(Color.surface)
        case .unsupported:
            Section {
                Text("Diesen Code kann diese Version der App nicht einlösen. Bitte aktualisiere Makarra.")
            }
            .listRowBackground(Color.surface)
        }
    }
}
