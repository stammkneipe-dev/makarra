import SwiftUI
import WidgetKit

/// Empty on purpose: the week, bodyweight, Live Activity, and control widgets arrive in later issues.
@main
struct FitWidgetsBundle: WidgetBundle {
    var body: some Widget {
        EmptyWidget()
    }
}

/// Placeholder so the bundle compiles; it offers no families, so nothing appears in the gallery.
private struct EmptyWidget: Widget {
    var body: some WidgetConfiguration {
        EmptyWidgetConfiguration()
    }
}
