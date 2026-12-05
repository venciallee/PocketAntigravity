import SwiftUI
#if canImport(WidgetKit)
import WidgetKit

@main
struct PocketAGYWatchWidgetsBundle: WidgetBundle {
    var body: some Widget {
        PocketAGYVoiceComplication()
        PocketAGYStatusComplication()
    }
}
#endif
