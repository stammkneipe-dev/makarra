import SwiftUI
import WidgetKit

/// Week and weight widgets, the rest Live Activity, and the "Training starten" control.
@main
struct MakarraWidgetsBundle: WidgetBundle {
    var body: some Widget {
        WeekWidget()
        WeightWidget()
        RestLiveActivity()
        StartWorkoutControl()
    }
}
