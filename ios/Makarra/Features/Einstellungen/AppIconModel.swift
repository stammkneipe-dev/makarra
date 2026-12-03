import Observation
import UIKit

/// The part of `UIApplication` that switches the app icon, so the model can be tested without it.
@MainActor
protocol AppIconSwitcher {
    var supportsAlternateIcons: Bool { get }
    var alternateIconName: String? { get }
    func setAlternateIconName(_ alternateIconName: String?) async throws
}

extension UIApplication: AppIconSwitcher {}

/// Einstellungen → App-Icon: the current choice, read from the system, and the switch to another one.
@MainActor
@Observable
final class AppIconModel {
    private(set) var selection: AppIconChoice
    /// The choice that iOS refused; shown as an alert.
    var failure: AppIconChoice?

    @ObservationIgnored private let switcher: any AppIconSwitcher

    init(switcher: any AppIconSwitcher) {
        self.switcher = switcher
        selection = AppIconChoice(alternateIconName: switcher.alternateIconName)
    }

    var isAvailable: Bool { switcher.supportsAlternateIcons }

    func refresh() {
        selection = AppIconChoice(alternateIconName: switcher.alternateIconName)
    }

    func choose(_ choice: AppIconChoice) async {
        guard choice != selection else { return }
        do {
            try await switcher.setAlternateIconName(choice.alternateIconName)
            selection = choice
        } catch {
            failure = choice
            refresh()
        }
    }
}
