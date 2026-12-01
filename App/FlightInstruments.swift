import Foundation

/// What airplane mode shows besides the speed: the direction of travel, the altitude, and whether
/// altitude and speed are rising or falling. It comes from the fixes the speed comes from, and like
/// them it stays in memory: the last half minute only, dropped when the app leaves the screen.
struct FlightInstruments {
    /// One fix, reduced to what airplane mode needs. Core Location marks an invalid value with a
    /// negative accuracy or course, which arrives here as nil.
    struct Sample: Equatable {
        let measuredAt: Date
        /// Metres per second, as the speed on screen has it.
        let speed: Double?
        /// Metres above sea level, from GPS. A barometer would give the cabin's pressure altitude.
        let altitude: Double?
        /// The altitude again where it is within `climbAccuracy`, the only kind a climb is judged
        /// by: after a tunnel GPS altitude can catch up by a hundred metres, and says it may be off.
        let climbAltitude: Double?
        /// Degrees clockwise from true north, in which the device moves over the ground. In a plane
        /// that is its track: a compass needle would follow the cabin's metal, not the flight.
        let course: Double?

        init(_ reading: SpeedReading, altitude: Double, verticalAccuracy: Double, course: Double,
             courseAccuracy: Double) {
            measuredAt = reading.measuredAt
            speed = reading.metersPerSecond
            self.altitude = verticalAccuracy > 0 && altitude.isFinite ? altitude : nil
            climbAltitude = verticalAccuracy <= FlightInstruments.climbAccuracy ? self.altitude : nil
            // Below walking pace the course wanders, so there is no direction to show.
            let isMoving = (reading.metersPerSecond ?? 0) >= SpeedReading.standstillSpeed
            self.course = isMoving && course.isFinite && course >= 0 && courseAccuracy >= 0
                ? course.truncatingRemainder(dividingBy: 360) : nil
        }
    }

    /// The labels of airplane mode's row. A value that is no longer current shows in grey, as the
    /// speed does.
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

    // What only a plane does, held through the whole window, so that airplane mode can switch
    // itself on in flight, by Marc's word of 2026-12-01. Each is far from what trains, cars and
    // roads reach, because a wrong switch is worse than a late one.
    /// Values a check for a flight needs, and the seconds they must span: more than a trend on
    /// screen needs, so that a few wrong fixes cannot make a flight.
    static let detectionCount = 15
    static let detectionSpan: TimeInterval = 20
    /// Seconds for which the fixes must go on showing a flight before it counts, without a gap
    /// longer than a speed stays current, so that an altitude catching up after a tunnel cannot.
    static let flightHold: TimeInterval = 20
    /// Metres per second faster than any train or car runs, 540 km/h: the fastest public ride, on
    /// Japan's maglev test line, reaches 505 km/h, and the fastest production car 496 km/h.
    static let flightSpeed = 150.0
    /// Metres per second of 360 km/h, which on the ground only lines and roads far below
    /// `highAltitude` reach.
    static let fastSpeed = 100.0
    /// Metres above anything that runs at `fastSpeed` on the ground: the highest high-speed line
    /// peaks at 3,607 m, at 250 km/h.
    static let highAltitude = 4_000.0
    /// Metres above any road or railway: the highest road reaches 5,913 m.
    static let flightAltitude = 6_000.0
    /// Metres per second of 180 km/h, which the two rules below need at least.
    static let highSpeed = 50.0
    /// Metres per second of climb, about 1,000 feet a minute, the least a climb must show.
    static let flightClimb = 5.0
    /// The share of the speed that a climb must also show, a grade of 8 %: railways stop at 4 %,
    /// motorways at 6 or 7 %, and airliners climb out at 8 to 23 %.
    static let flightGrade = 0.08
    /// Metres of vertical accuracy within which an altitude counts towards a climb.
    static let climbAccuracy = 30.0

    private static let compassPoints = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]

    /// The fixes of the last `window` seconds, oldest first.
    private(set) var samples: [Sample] = []
    /// Whether the fixes have shown a flight since these instruments started. It stays true, so
    /// that the switch to airplane mode happens once each time the app becomes active, and a
    /// switch back by hand holds until then.
    private(set) var hasSeenFlight = false
    /// Since when the fixes have shown a flight without a break, nil while they do not.
    private var flightSince: Date?

    mutating func record(_ sample: Sample) {
        if let newest = samples.last {
            // Core Location delivers fixes in order. One that is not newer, such as a cached one,
            // could only bend a trend.
            guard sample.measuredAt > newest.measuredAt else { return }
            // A gap starts the hold again, so that it never spans a tunnel.
            if sample.measuredAt.timeIntervalSince(newest.measuredAt) > SpeedReading.maximumAge {
                flightSince = nil
            }
        }
        samples.append(sample)
        samples.removeAll { sample.measuredAt.timeIntervalSince($0.measuredAt) > Self.window }
        guard !hasSeenFlight else { return }
        guard showsFlight(at: sample.measuredAt) else {
            flightSince = nil
            return
        }
        let since = flightSince ?? sample.measuredAt
        flightSince = since
        hasSeenFlight = sample.measuredAt.timeIntervalSince(since) >= Self.flightHold
    }

    /// Whether the window holds a flight beyond reasonable doubt: every fix faster than any train
    /// or car, or every fix both fast and higher than the ground allows at that speed, or a climb
    /// steeper than any road or railway, held through the window and not one altitude that jumped.
    func showsFlight(at now: Date) -> Bool {
        let speeds = series(of: \.speed, at: now)
        guard Self.isEvidence(speeds), let slowest = speeds.map({ $0.value }).min() else { return false }
        if slowest >= Self.flightSpeed {
            return true
        }
        let altitudes = series(of: \.altitude, at: now)
        if Self.isEvidence(altitudes), let lowest = altitudes.map({ $0.value }).min(),
           (slowest >= Self.fastSpeed && lowest >= Self.highAltitude)
            || (slowest >= Self.highSpeed && lowest >= Self.flightAltitude) {
            return true
        }
        let climb = series(of: \.climbAltitude, at: now)
        guard slowest >= Self.highSpeed, Self.isEvidence(climb), let first = climb.first,
              let last = climb.last
        else { return false }
        let meanSpeed = speeds.reduce(0) { $0 + $1.value } / Double(speeds.count)
        guard Self.slope(climb) >= max(Self.flightClimb, Self.flightGrade * meanSpeed) else { return false }
        let third = (last.time - first.time) / 3
        let highestEarly = climb.filter { $0.time <= first.time + third }.map { $0.value }.max()
        let lowestLate = climb.filter { $0.time >= last.time - third }.map { $0.value }.min()
        guard let highestEarly, let lowestLate else { return false }
        return lowestLate > highestEarly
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

    /// Only a current fix and a long enough stretch make a trend.
    private static func isTrend(_ points: [Point], count: Int = 3, span: TimeInterval = minimumSpan) -> Bool {
        guard points.count >= count, let first = points.first, let last = points.last else { return false }
        return -last.time <= SpeedReading.maximumAge && last.time - first.time >= span
    }

    private static func isEvidence(_ points: [Point]) -> Bool {
        isTrend(points, count: detectionCount, span: detectionSpan)
    }

    /// How fast a value changes, per second, by least squares over the window.
    private func slope(of value: KeyPath<Sample, Double?>, at now: Date) -> Double? {
        let points = series(of: value, at: now)
        return Self.isTrend(points) ? Self.slope(points) : nil
    }

    private static func slope(_ points: [Point]) -> Double {
        let count = Double(points.count)
        let meanTime = points.reduce(0) { $0 + $1.time } / count
        let meanValue = points.reduce(0) { $0 + $1.value } / count
        let covariance = points.reduce(0) { $0 + ($1.time - meanTime) * ($1.value - meanValue) }
        let variance = points.reduce(0) { $0 + ($1.time - meanTime) * ($1.time - meanTime) }
        return covariance / variance
    }
}
