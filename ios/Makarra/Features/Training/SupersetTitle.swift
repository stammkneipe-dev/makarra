import SwiftUI

/// A section header name: "A · Bankdrücken" with a link symbol in a superset (ADR-012), else the
/// name alone. VoiceOver reads "Bankdrücken, Supersatz mit Rudern".
struct SupersetTitle: View {
    let name: String
    let letter: String?
    let partners: [String]

    var body: some View {
        if let letter {
            Label {
                Text("\(letter) · \(name)")
            } icon: {
                Image(systemName: "link").foregroundStyle(Color.kraft)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("\(name), Supersatz mit \(partners.formatted(.list(type: .and)))"))
        } else {
            Text(name)
        }
    }
}
