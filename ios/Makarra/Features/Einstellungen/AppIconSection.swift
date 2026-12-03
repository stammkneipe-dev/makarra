import SwiftUI

/// Einstellungen → App-Icon: a row with the current icon that opens the picker.
struct AppIconSection: View {
    let model: AppIconModel

    var body: some View {
        if model.isAvailable {
            Section {
                NavigationLink {
                    AppIconPicker(model: model)
                } label: {
                    LabeledContent {
                        Text(model.selection.title)
                    } label: {
                        Label {
                            Text("App-Icon")
                        } icon: {
                            AppIconPreview(choice: model.selection, size: 28)
                        }
                    }
                    .typeRole(.body)
                }
            } header: {
                Text("App-Icon")
            } footer: {
                AppIconFooter()
            }
            .listRowBackground(Color.surface)
        }
    }
}

/// The four choices with a preview each and a checkmark on the current one.
struct AppIconPicker: View {
    @Bindable var model: AppIconModel

    var body: some View {
        List {
            Section {
                ForEach(AppIconChoice.allCases) { choice in
                    Button {
                        Task { await model.choose(choice) }
                    } label: {
                        AppIconRow(choice: choice, selected: choice == model.selection)
                    }
                }
            } footer: {
                AppIconFooter()
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("App-Icon")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { model.refresh() }
        .alert("App-Icon nicht geändert", item: $model.failure) { _ in
            Button("OK", role: .cancel) {}
        } message: { choice in
            Text("iOS hat den Wechsel zu „\(choice.title)“ nicht übernommen. Bitte erneut versuchen.")
        }
    }
}

private struct AppIconRow: View {
    let choice: AppIconChoice
    let selected: Bool

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            AppIconPreview(choice: choice, size: 48)
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(choice.title)
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                if let detail = choice.detail {
                    Text(detail)
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
            Spacer(minLength: Theme.Space.row)
            if selected {
                Image(systemName: "checkmark")
                    .fontWeight(.semibold)
                    .foregroundStyle(Color.kraft)
                    .accessibilityHidden(true)
            }
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// A rounded copy of the icon; the corner follows the Home Screen's ratio of about 22 %.
struct AppIconPreview: View {
    let choice: AppIconChoice
    let size: CGFloat

    var body: some View {
        Image(choice.preview)
            .resizable()
            .scaledToFill()
            .frame(width: size, height: size)
            .clipShape(.rect(cornerRadius: size * 0.225, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: size * 0.225, style: .continuous)
                    .strokeBorder(Color.hairline, lineWidth: Theme.Size.cardStroke)
            }
            .accessibilityHidden(true)
    }
}

private struct AppIconFooter: View {
    var body: some View {
        Text("iOS bestätigt den Wechsel kurz mit einer Meldung.")
            .typeRole(.caption)
            .foregroundStyle(Color.inkTertiary)
    }
}
