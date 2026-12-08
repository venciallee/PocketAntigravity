import SwiftUI
#if canImport(WidgetKit)
import WidgetKit

@main
struct PocketIonWatchWidgetsBundle: WidgetBundle {
    var body: some Widget {
        PocketIonVoiceComplication()
        PocketIonStatusComplication()
    }
}
#endif
