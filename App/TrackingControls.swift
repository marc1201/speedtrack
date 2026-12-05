import SwiftUI

/// The buttons that start, pause, resume and stop the path on the map, by Marc's word of
/// 2026-12-05. Stop removes the path, which is saved nowhere yet, so it asks first.
struct TrackingControls: View {
    @ObservedObject var monitor: SpeedMonitor
    @State private var confirmsStop = false

    var body: some View {
        HStack(spacing: 12) {
            switch monitor.route.state {
            case .off:
                Button("Start tracking", systemImage: "record.circle", action: monitor.startTracking)
                    // Approximate fixes are too coarse for a path, as they are for a speed.
                    .disabled(monitor.access != .precise)
            case .recording:
                Button("Pause", systemImage: "pause.fill", action: monitor.pauseTracking)
            case .paused:
                Button("Resume", systemImage: "play.fill", action: monitor.resumeTracking)
            }
            if monitor.route.state != .off {
                Button("Stop tracking", systemImage: "stop.fill", role: .destructive) {
                    confirmsStop = true
                }
            }
        }
        .buttonStyle(.bordered)
        .lineLimit(1)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .confirmationDialog("Stop tracking?", isPresented: $confirmsStop, titleVisibility: .visible) {
            Button("Stop and remove the path", role: .destructive, action: monitor.stopTracking)
        } message: {
            Text("The path is not saved.")
        }
    }
}
