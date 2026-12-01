import SwiftUI
import WidgetKit

/// The rest Live Activity and the "Training starten" control. The week and bodyweight widgets arrive with #17.
@main
struct MakarraWidgetsBundle: WidgetBundle {
    var body: some Widget {
        RestLiveActivity()
        StartWorkoutControl()
    }
}
