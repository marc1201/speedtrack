import XCTest
@testable import SpeedTrack

final class TravelInstrumentsTests: XCTestCase {
    private let now = Date(timeIntervalSinceReferenceDate: 1_000)
    private let english = Locale(identifier: "en_US")

    /// A fix `seconds` after `now`, by default of a plane flying east at 250 m/s and 10,000 m.
    private func fix(
        after seconds: TimeInterval = 0,
        speed: Double = 250,
        altitude: Double = 10_000,
        verticalAccuracy: Double = 10,
        course: Double = 90,
        courseAccuracy: Double = 1
    ) -> TravelInstruments.Sample {
        TravelInstruments.Sample(
            SpeedReading(rawSpeed: speed, measuredAt: now.addingTimeInterval(seconds)),
            altitude: altitude,
            verticalAccuracy: verticalAccuracy,
            course: course,
            courseAccuracy: courseAccuracy
        )
    }

    private func recorded(_ fixes: TravelInstruments.Sample...) -> TravelInstruments {
        var instruments = TravelInstruments()
        fixes.forEach { instruments.record($0) }
        return instruments
    }

    /// One fix a second up to `now`, which ends at `speed` and `altitude`, climbing and speeding up
    /// at steady rates per second. By default it spans 40 seconds, more than the window.
    private func flight(
        from start: TimeInterval = -40,
        speed: Double = 250,
        altitude: Double = 10_000,
        climb: Double = 0,
        acceleration: Double = 0
    ) -> TravelInstruments {
        var instruments = TravelInstruments()
        for second in stride(from: start, through: 0, by: 1) {
            instruments.record(fix(
                after: second,
                speed: speed + acceleration * second,
                altitude: altitude + climb * second
            ))
        }
        return instruments
    }

    private func labels(
        _ instruments: TravelInstruments,
        after seconds: TimeInterval = 0,
        in unit: SpeedUnit = .kilometersPerHour,
        locale: Locale? = nil
    ) -> TravelInstruments.Shown {
        instruments.shown(in: unit, at: now.addingTimeInterval(seconds), locale: locale ?? english)
    }

    func testNothingRecordedShowsNothing() {
        XCTAssertEqual(labels(TravelInstruments()), TravelInstruments.Shown())
        XCTAssertEqual(TravelInstruments.Shown().direction, "--")
        XCTAssertEqual(TravelInstruments.Shown().altitude, "--")
        XCTAssertEqual(TravelInstruments.Shown().climb, "--")
        XCTAssertEqual(TravelInstruments.Shown().speedChange, "--")
    }

    func testDirectionNamesTheNearestOfEightPoints() {
        let cases: [(course: Double, label: String)] = [
            (0, "N 0°"), (22.4, "N 22°"), (22.5, "NE 23°"), (90, "E 90°"), (181, "S 181°"),
            (247.4, "SW 247°"), (247.6, "W 248°"), (315, "NW 315°"), (359.6, "N 0°"),
        ]
        for (course, label) in cases {
            let result = labels(recorded(fix(course: course)))
            XCTAssertEqual(result.direction, label, "course \(course)")
            XCTAssertEqual(result.course, course)
            XCTAssertTrue(result.directionIsCurrent)
        }
    }

    func testNoDirectionWithoutACourseOrBelowWalkingPace() {
        let fixes = [fix(course: -1), fix(courseAccuracy: -1), fix(speed: 0.5), fix(speed: -1)]
        for still in fixes {
            let result = labels(recorded(still))
            XCTAssertEqual(result.direction, "--")
            XCTAssertNil(result.course)
            // The altitude needs no movement.
            XCTAssertEqual(result.altitude, "10,000 m")
        }
    }

    func testValuesTurnGreyAfterTheSpeedsMaximumAgeAndGoAfterTheWindow() {
        let one = recorded(fix())
        let current = labels(one, after: SpeedReading.maximumAge)
        XCTAssertTrue(current.directionIsCurrent)
        XCTAssertTrue(current.altitudeIsCurrent)

        let old = labels(one, after: SpeedReading.maximumAge + 0.1)
        XCTAssertEqual(old.direction, "E 90°")
        XCTAssertFalse(old.directionIsCurrent)
        XCTAssertEqual(old.altitude, "10,000 m")
        XCTAssertFalse(old.altitudeIsCurrent)

        XCTAssertEqual(labels(one, after: TravelInstruments.window), old)
        XCTAssertEqual(labels(one, after: TravelInstruments.window + 0.1), TravelInstruments.Shown())
    }

    func testAltitudeIsInFeetWithMilesAndInMetresOtherwise() {
        let high = recorded(fix(altitude: 10_970))
        XCTAssertEqual(labels(high, in: .kilometersPerHour).altitude, "10,970 m")
        XCTAssertEqual(labels(high, in: .metersPerSecond).altitude, "10,970 m")
        XCTAssertEqual(labels(high, in: .minutesPerKilometer).altitude, "10,970 m")
        XCTAssertEqual(labels(high, in: .milesPerHour).altitude, "35,991 ft")
        XCTAssertEqual(labels(high, in: .minutesPerMile).altitude, "35,991 ft")
        XCTAssertEqual(labels(high, locale: Locale(identifier: "de_DE")).altitude, "10.970 m")
        XCTAssertEqual(labels(recorded(fix(altitude: -12.4))).altitude, "-12 m")
    }

    func testAnInvalidAltitudeLeavesTheLastValidOne() {
        let result = labels(recorded(
            fix(after: -1, altitude: 9_990),
            fix(after: 0, altitude: 0, verticalAccuracy: -1)
        ))
        XCTAssertEqual(result.altitude, "9,990 m")
        XCTAssertTrue(result.altitudeIsCurrent)
    }

    func testClimbAndDescentAreMetresASecondOrFeetAMinute() {
        XCTAssertEqual(labels(flight(climb: 8)).climb, "↑ 8 m/s")
        XCTAssertEqual(labels(flight(climb: 8), in: .milesPerHour).climb, "↑ 1,600 ft/min")
        XCTAssertEqual(labels(flight(climb: -6)).climb, "↓ 6 m/s")
        XCTAssertEqual(labels(flight(climb: -6), in: .minutesPerMile).climb, "↓ 1,200 ft/min")
        XCTAssertEqual(labels(flight(climb: 0.4)).climb, "Level")
        XCTAssertEqual(labels(flight(climb: -0.4)).climb, "Level")
    }

    func testATrendNeedsTenSecondsThreeFixesAndACurrentOne() {
        XCTAssertEqual(labels(flight(from: -9, climb: 8)).climb, "--")
        XCTAssertEqual(labels(flight(from: -9, acceleration: 1)).speedChange, "--")
        XCTAssertEqual(labels(flight(from: -10, climb: 8)).climb, "↑ 8 m/s")

        let twoFixes = recorded(fix(after: -12, altitude: 9_904), fix(after: 0, altitude: 10_000))
        XCTAssertEqual(labels(twoFixes).climb, "--")

        let climbing = flight(climb: 8)
        XCTAssertEqual(labels(climbing, after: SpeedReading.maximumAge).climb, "↑ 8 m/s")
        XCTAssertEqual(labels(climbing, after: SpeedReading.maximumAge + 0.1).climb, "--")
        XCTAssertEqual(labels(climbing, after: SpeedReading.maximumAge + 0.1).speedChange, "--")
    }

    func testSpeedChangeIsAMinutesWorthInTheUnitsSpeed() {
        let rising = flight(acceleration: 25 / 3.6 / 60)
        XCTAssertEqual(labels(rising).speedChange, "↑ 25 km/h")
        XCTAssertEqual(labels(rising).speedChangePeriod, "a minute")
        XCTAssertEqual(labels(rising, in: .minutesPerKilometer).speedChange, "↑ 25 km/h")
        XCTAssertEqual(labels(rising, in: .metersPerSecond).speedChange, "↑ 6.9 m/s")
        XCTAssertEqual(labels(rising, in: .milesPerHour).speedChange, "↑ 16 mph")
        XCTAssertEqual(labels(rising, in: .minutesPerMile).speedChange, "↑ 16 mph")

        XCTAssertEqual(labels(flight(acceleration: -0.05)).speedChange, "↓ 11 km/h")

        let steady = labels(flight(acceleration: 0.5 / 60))
        XCTAssertEqual(steady.speedChange, "Steady")
        XCTAssertEqual(steady.speedChangePeriod, "")
    }

    func testOnlyNewerFixesWithinTheWindowAreKept() {
        var instruments = recorded(fix(after: -40), fix(after: 0))
        XCTAssertEqual(instruments.samples.map(\.measuredAt), [now])
        instruments.record(fix(after: -1))
        instruments.record(fix(after: 0, altitude: 0))
        XCTAssertEqual(instruments.samples.map(\.measuredAt), [now])
        XCTAssertEqual(labels(instruments).altitude, "10,000 m")
    }
}
