import SwiftUI
#if canImport(WidgetKit)
import WidgetKit

@main
struct AGPocketWatchWidgetsBundle: WidgetBundle {
    var body: some Widget {
        PocketAGYVoiceComplication()
        PocketAGYStatusComplication()
    }
}
#endif
