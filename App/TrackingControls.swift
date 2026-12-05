import SwiftUI

/// The buttons that start, pause, resume and stop the path on the map, by Marc's word of
/// 2026-12-05. They sit on the map. Start, Pause and Resume are one button that stays in the
/// middle, so the button under the finger never turns into Stop. Stop is small, at the map's edge,
/// and asks first, because it removes the path, which is saved nowhere yet.
struct TrackingControls: View {
    @ObservedObject var monitor: SpeedMonitor
    @State private var confirmsStop = false
    @ScaledMetric(relativeTo: .body) private var stopSize: CGFloat = 44

    var body: some View {
        primary
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .lineLimit(1)
            .frame(maxWidth: .infinity)
            .overlay(alignment: .leading) {
                if monitor.route.state != .off {
                    Button(role: .destructive) {
                        confirmsStop = true
                    } label: {
                        Image(systemName: "stop.fill")
                            .foregroundStyle(.red)
                            .frame(width: stopSize, height: stopSize)
                            .background(.regularMaterial, in: Circle())
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Stop tracking")
                    .padding(.leading, 12)
                }
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            .confirmationDialog("Stop tracking?", isPresented: $confirmsStop, titleVisibility: .visible) {
                Button("Stop and remove the path", role: .destructive, action: monitor.stopTracking)
            } message: {
                Text("The path is not saved.")
            }
    }

    @ViewBuilder
    private var primary: some View {
        switch monitor.route.state {
        case .off:
            Button("Start tracking", systemImage: "record.circle", action: monitor.startTracking)
                // Approximate fixes are too coarse for a path, as they are for a speed.
                .disabled(monitor.access != .precise)
        case .recording:
            Button("Pause", systemImage: "pause.fill", action: monitor.pauseTracking)
                .accessibilityLabel("Pause tracking")
        case .paused:
            Button("Resume", systemImage: "play.fill", action: monitor.resumeTracking)
                .accessibilityLabel("Resume tracking")
        }
    }
}
