import SwiftUI

struct ContentView: View {
    @StateObject private var monitor = SpeedMonitor()
    @AppStorage("speedUnit") private var unit: SpeedUnit = .default(for: .current)
    @AppStorage("map") private var map: MapChoice = .apple
    @EnvironmentObject private var countryMaps: CountryMapStore
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.locale) private var locale
    @Environment(\.dynamicTypeSize) private var typeSize
    /// How far the tracking buttons sit above the map's bottom edge, clear of the credits there,
    /// which grow with the text.
    @ScaledMetric(relativeTo: .caption2) private var controlsLift: CGFloat = 40

    var body: some View {
        VStack(spacing: 16) {
            // Redrawn every second, so a speed that stops updating turns grey.
            TimelineView(.periodic(from: .now, by: 1)) { timeline in
                let speed = monitor.speedometer.shown(in: unit, at: timeline.date)
                VStack(spacing: 12) {
                    // The speed, its unit and the line that says why a speed may be missing read as
                    // one group.
                    VStack(spacing: 2) {
                        // The speed comes first, so it may take the whole width, and it shrinks to
                        // the height that its half leaves. A label too wide for it, such as a pace,
                        // shrinks further and is lower, so a hidden digit keeps the height, and the
                        // lines below do not move with the unit or the speed.
                        ZStack {
                            Text(verbatim: "0")
                                .font(Self.speedFont)
                                .lineLimit(1)
                                .minimumScaleFactor(Self.speedMinimumScale)
                                .hidden()
                            Text(speed.label)
                                .font(Self.speedFont)
                                .monospacedDigit()
                                .minimumScaleFactor(Self.speedMinimumScale)
                                .lineLimit(1)
                                // Grey marks the last speed measured, and the line below says why
                                // no current one comes in.
                                .foregroundStyle(speed.isCurrent ? HierarchicalShapeStyle.primary : .secondary)
                        }
                        Text(unit.title)
                            .font(.title2)
                            .foregroundStyle(.secondary)
                        // One line, which every message fits on the narrowest iPhone, and two at
                        // the accessibility sizes. Its height stays the same whatever the message,
                        // so a longer one cannot move the number.
                        Text(monitor.access.message(for: monitor.speedometer.latest, at: timeline.date))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .lineLimit(typeSize.isAccessibilitySize ? 2 : 1, reservesSpace: true)
                            .minimumScaleFactor(0.8)
                    }
                    // Quieter than the speed, which it must not compete with.
                    ZStack {
                        Text(verbatim: "0")
                            .font(.title3)
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                            .hidden()
                        Text(monitor.speedometer.topSpeedLine(in: unit, at: timeline.date))
                            .font(.title3)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.5)
                            .foregroundStyle(.secondary)
                    }
                    // The instruments' row belongs to the numbers, so it too takes room from the
                    // speed, never from the map. It shows on every trip, by Marc's word of
                    // 2026-12-05, which replaced airplane mode.
                    InstrumentPanel(shown: monitor.instruments.shown(in: unit, at: timeline.date, locale: locale))
                }
                // Larger text would leave the speed no room in its half.
                .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            }
            // The numbers and the map always get the same height, by Marc's word of 2026-11-18: on
            // a short or wide screen the speed shrinks, not the map. Both take any height offered,
            // so the stack gives them equal shares. The unit is chosen in Settings, by Marc's word
            // of 2026-12-01.
            .frame(maxHeight: .infinity)
            mapView
                // The tracking buttons act on the path, so they sit on the map, within the thumb's
                // reach, and take no height from the speed. They clear the map's credits below.
                .overlay(alignment: .bottom) {
                    TrackingControls(monitor: monitor)
                        .padding(.bottom, controlsLift)
                }
                .frame(maxHeight: .infinity)
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .padding()
        .onChange(of: scenePhase, initial: true) { _, phase in
            let onScreen = phase == .active
            UIApplication.shared.isIdleTimerDisabled = onScreen
            if onScreen {
                monitor.start()
            } else {
                monitor.stop()
            }
        }
    }

    private static let speedFont = Font.system(size: 200, weight: .bold, design: .rounded)
    /// How far the speed may shrink to fit its half, which is shortest on the smallest iPhone with
    /// large text. Both of its texts use it, so the hidden digit and the label fit the same height.
    private static let speedMinimumScale: CGFloat = 0.25

    @ViewBuilder
    private var mapView: some View {
        let speed = monitor.speedometer.latest.metersPerSecond
        switch map {
        case .apple:
            PositionMap(location: monitor.location, speed: speed, route: monitor.route)
        case .outlines:
            LibreMap(location: monitor.location, speed: speed, route: monitor.route, countries: nil)
        case .openStreetMap:
            LibreMap(
                location: monitor.location,
                speed: speed,
                route: monitor.route,
                countries: countryMaps.readyFiles
            )
        }
    }
}
