import SwiftUI

/// The row under the speed: a compass with the direction of travel, the altitude and its climb,
/// and how much the speed changes in a minute.
struct InstrumentPanel: View {
    let shown: TravelInstruments.Shown

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(spacing: 2) {
                // As tall as the caption and value beside it, so the line under the dial lines up
                // with theirs at every text size.
                ZStack {
                    VStack(spacing: 2) {
                        Text(verbatim: "0").font(.caption)
                        Text(verbatim: "0").font(.headline)
                    }
                    .hidden()
                    CompassDial(course: shown.course)
                }
                Text(shown.direction)
                    .font(.subheadline)
            }
            .foregroundStyle(shown.directionIsCurrent ? HierarchicalShapeStyle.primary : .secondary)
            .frame(maxWidth: .infinity)
            .accessibilityElement(children: .combine)
            .accessibilityLabel("Direction")
            .accessibilityValue(shown.direction)
            column("Altitude", value: shown.altitude, detail: shown.climb, isCurrent: shown.altitudeIsCurrent)
            column(
                "Speed",
                value: shown.speedChange,
                detail: shown.speedChangePeriod,
                isCurrent: shown.speedChange != SpeedReading.unknownLabel
            )
        }
        .monospacedDigit()
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private func column(_ caption: String, value: String, detail: String, isCurrent: Bool) -> some View {
        VStack(spacing: 2) {
            Text(caption)
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.headline)
                .foregroundStyle(isCurrent ? HierarchicalShapeStyle.primary : .secondary)
            // An empty detail keeps its line, so nothing in the row moves when one appears.
            Text(detail.isEmpty ? " " : detail)
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }
}

/// A compass with north up and a needle along the direction of travel, or none without one. It
/// grows with the text, a little shorter than a caption and a value, which set its row's height.
private struct CompassDial: View {
    let course: Double?
    @ScaledMetric(relativeTo: .headline) private var size: CGFloat = 36

    var body: some View {
        ZStack {
            Circle()
                .strokeBorder(.secondary, lineWidth: 1.5)
            Text(verbatim: "N")
                .font(.system(size: size * 0.23, weight: .bold))
                .foregroundStyle(.secondary)
                .offset(y: -size * 0.31)
            if let course {
                Image(systemName: "location.north.fill")
                    .font(.system(size: size * 0.36))
                    .rotationEffect(.degrees(course))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
