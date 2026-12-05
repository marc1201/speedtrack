import Foundation

/// What the row under the speed shows: the direction of travel, the altitude, and whether altitude
/// and speed are rising or falling. It comes from the fixes the speed comes from, and like them it
/// stays in memory: the last half minute only, dropped when the app leaves the screen.
struct TravelInstruments {
    /// One fix, reduced to what the row needs. Core Location marks an invalid value with a negative
    /// accuracy or course, which arrives here as nil.
    struct Sample: Equatable {
        let measuredAt: Date
        /// Metres per second, as the speed on screen has it.
        let speed: Double?
        /// Metres above sea level, from GPS. A barometer would give the cabin's pressure altitude.
        let altitude: Double?
        /// Degrees clockwise from true north, in which the device moves over the ground. In a plane
        /// that is its track: a compass needle would follow the cabin's metal, not the flight.
        let course: Double?

        init(_ reading: SpeedReading, altitude: Double, verticalAccuracy: Double, course: Double,
             courseAccuracy: Double) {
            measuredAt = reading.measuredAt
            speed = reading.metersPerSecond
            self.altitude = verticalAccuracy > 0 && altitude.isFinite ? altitude : nil
            // Below walking pace the course wanders, so there is no direction to show.
            let isMoving = (reading.metersPerSecond ?? 0) >= SpeedReading.standstillSpeed
            self.course = isMoving && course.isFinite && course >= 0 && courseAccuracy >= 0
                ? course.truncatingRemainder(dividingBy: 360) : nil
        }
    }

    /// The labels of the row. A value that is no longer current shows in grey, as the speed does.
    struct Shown: Equatable {
        var direction = SpeedReading.unknownLabel
        /// The compass needle's angle, nil without a direction.
        var course: Double?
        var directionIsCurrent = false
        var altitude = SpeedReading.unknownLabel
        var altitudeIsCurrent = false
        var climb = SpeedReading.unknownLabel
        var speedChange = SpeedReading.unknownLabel
        /// What the speed change is counted over: empty unless it is a number.
        var speedChangePeriod = ""
    }

    /// Seconds of fixes the trends look back over. An older value is not shown at all, as a location
    /// no longer is.
    static let window = SpeedReading.locationMaximumAge
    /// Seconds the fixes of a trend must span, so that a moment of GPS noise makes none.
    static let minimumSpan: TimeInterval = 10
    /// Metres per second of climb or descent below which the altitude counts as level: about 100
    /// feet a minute, the least a plane's instrument shows.
    static let levelClimb = 0.5
    /// Metres per second gained or lost in a minute below which the speed counts as steady.
    static let steadyChange = 1.0

    private static let compassPoints = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]

    /// The fixes of the last `window` seconds, oldest first.
    private(set) var samples: [Sample] = []

    mutating func record(_ sample: Sample) {
        // Core Location delivers fixes in order. One that is not newer, such as a cached one, could
        // only bend a trend.
        if let newest = samples.last, sample.measuredAt <= newest.measuredAt {
            return
        }
        samples.append(sample)
        samples.removeAll { sample.measuredAt.timeIntervalSince($0.measuredAt) > Self.window }
    }

    func shown(in unit: SpeedUnit, at now: Date, locale: Locale) -> Shown {
        var shown = Shown()
        if let sample = newest(\.course, at: now), let course = sample.course {
            let point = Self.compassPoints[Int((course + 22.5) / 45) % 8]
            shown.direction = "\(point) \(Int(course.rounded()) % 360)°"
            shown.course = course
            shown.directionIsCurrent = isCurrent(sample, at: now)
        }
        if let sample = newest(\.altitude, at: now), let altitude = sample.altitude {
            shown.altitude = unit.altitudeLabel(meters: altitude, locale: locale)
            shown.altitudeIsCurrent = isCurrent(sample, at: now)
        }
        if let climb = slope(of: \.altitude, at: now) {
            shown.climb = abs(climb) < Self.levelClimb
                ? "Level"
                : "\(Self.arrow(climb)) \(unit.climbLabel(metersPerSecond: abs(climb), locale: locale))"
        }
        if let change = slope(of: \.speed, at: now).map({ $0 * 60 }) {
            if abs(change) < Self.steadyChange {
                shown.speedChange = "Steady"
            } else {
                let rate = unit.rateUnit
                shown.speedChange = "\(Self.arrow(change)) \(rate.label(metersPerSecond: abs(change))) \(rate.title)"
                shown.speedChangePeriod = "a minute"
            }
        }
        return shown
    }

    private static func arrow(_ change: Double) -> String {
        change > 0 ? "↑" : "↓"
    }

    private func newest(_ value: KeyPath<Sample, Double?>, at now: Date) -> Sample? {
        samples.last { $0[keyPath: value] != nil && now.timeIntervalSince($0.measuredAt) <= Self.window }
    }

    private func isCurrent(_ sample: Sample, at now: Date) -> Bool {
        now.timeIntervalSince(sample.measuredAt) <= SpeedReading.maximumAge
    }

    /// One value of a fix, at its time in seconds before `now` (negative).
    private struct Point {
        let time: Double
        let value: Double
    }

    /// A value's fixes within the window, oldest first.
    private func series(of value: KeyPath<Sample, Double?>, at now: Date) -> [Point] {
        samples.compactMap { sample -> Point? in
            guard let reading = sample[keyPath: value],
                  now.timeIntervalSince(sample.measuredAt) <= Self.window
            else { return nil }
            return Point(time: sample.measuredAt.timeIntervalSince(now), value: reading)
        }
    }

    /// How fast a value changes, per second, by least squares over the window. Only three fixes, a
    /// current one and a stretch of `minimumSpan` make a trend.
    private func slope(of value: KeyPath<Sample, Double?>, at now: Date) -> Double? {
        let points = series(of: value, at: now)
        guard points.count >= 3, let first = points.first, let last = points.last,
              -last.time <= SpeedReading.maximumAge, last.time - first.time >= Self.minimumSpan
        else { return nil }
        let count = Double(points.count)
        let meanTime = points.reduce(0) { $0 + $1.time } / count
        let meanValue = points.reduce(0) { $0 + $1.value } / count
        let covariance = points.reduce(0) { $0 + ($1.time - meanTime) * ($1.value - meanValue) }
        let variance = points.reduce(0) { $0 + ($1.time - meanTime) * ($1.time - meanTime) }
        return covariance / variance
    }
}
