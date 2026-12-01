import XCTest
@testable import SpeedTrack

final class FlightInstrumentsTests: XCTestCase {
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
    ) -> FlightInstruments.Sample {
        FlightInstruments.Sample(
            SpeedReading(rawSpeed: speed, measuredAt: now.addingTimeInterval(seconds)),
            altitude: altitude,
            verticalAccuracy: verticalAccuracy,
            course: course,
            courseAccuracy: courseAccuracy
        )
    }

    private func recorded(_ fixes: FlightInstruments.Sample...) -> FlightInstruments {
        var instruments = FlightInstruments()
        fixes.forEach { instruments.record($0) }
        return instruments
    }

    /// One fix a second up to `now`, which ends at `speed` and `altitude`, climbing and speeding up
    /// at steady rates per second. By default it spans the 40 seconds that a switch to airplane
    /// mode needs: 20 to make the evidence, and 20 more to hold it.
    private func flight(
        from start: TimeInterval = -40,
        speed: Double = 250,
        altitude: Double = 10_000,
        climb: Double = 0,
        acceleration: Double = 0,
        verticalAccuracy: Double = 10
    ) -> FlightInstruments {
        var instruments = FlightInstruments()
        for second in stride(from: start, through: 0, by: 1) {
            instruments.record(fix(
                after: second,
                speed: speed + acceleration * second,
                altitude: altitude + climb * second,
                verticalAccuracy: verticalAccuracy
            ))
        }
        return instruments
    }

    private func labels(
        _ instruments: FlightInstruments,
        after seconds: TimeInterval = 0,
        in unit: SpeedUnit = .kilometersPerHour,
        locale: Locale? = nil
    ) -> FlightInstruments.Shown {
        instruments.shown(in: unit, at: now.addingTimeInterval(seconds), locale: locale ?? english)
    }

    func testNothingRecordedShowsNothing() {
        XCTAssertEqual(labels(FlightInstruments()), FlightInstruments.Shown())
        XCTAssertEqual(FlightInstruments.Shown().direction, "--")
        XCTAssertEqual(FlightInstruments.Shown().altitude, "--")
        XCTAssertEqual(FlightInstruments.Shown().climb, "--")
        XCTAssertEqual(FlightInstruments.Shown().speedChange, "--")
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

        XCTAssertEqual(labels(one, after: FlightInstruments.window), old)
        XCTAssertEqual(labels(one, after: FlightInstruments.window + 0.1), FlightInstruments.Shown())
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

    func testAnAirlinersSpeedShowsAFlight() {
        XCTAssertTrue(flight().hasSeenFlight)
        XCTAssertTrue(flight(speed: FlightInstruments.flightSpeed, altitude: 300).hasSeenFlight)
        XCTAssertFalse(flight(speed: FlightInstruments.flightSpeed - 1, altitude: 300).hasSeenFlight)
    }

    func testEachRuleSwitchesAfterFortySecondsOfFixes() {
        let flights: [(speed: Double, altitude: Double, climb: Double)] = [
            (152, 300, 0),      // faster than anything on the ground
            (110, 4_500, 0),    // fast and high
            (55, 6_100, 0),     // above any road
            (80, 900, 12),      // a jet's climb, a 15 % grade
            (65, 900, 7.6),     // a turboprop's, 12 %
        ]
        for (speed, altitude, climb) in flights {
            let label = "\(speed) m/s at \(altitude) m climbing \(climb) m/s"
            XCTAssertTrue(flight(speed: speed, altitude: altitude, climb: climb).hasSeenFlight, label)
            XCTAssertFalse(flight(from: -39, speed: speed, altitude: altitude, climb: climb).hasSeenFlight, label)
        }
    }

    func testTheFastestTrainsAndCarsShowNoFlight() {
        // Two minutes each of Japan's maglev rides at 500 km/h, level and up the line's 4 % grade;
        // of a high-speed train at 300 km/h up 4 % and at 430 km/h on the level; of a car at
        // 300 km/h up a motorway's 6 %; and of 200 km/h on the highest roads.
        let rides: [(speed: Double, altitude: Double, climb: Double)] = [
            (139, 300, 0), (139, 1_000, 5.6), (83.3, 1_000, 3.3), (119.5, 20, 0), (83, 1_000, 5),
            (55, 4_700, 0),
        ]
        for (speed, altitude, climb) in rides {
            let ride = flight(from: -120, speed: speed, altitude: altitude, climb: climb)
            XCTAssertFalse(ride.hasSeenFlight, "\(speed) m/s at \(altitude) m climbing \(climb) m/s")
        }
    }

    func testOneFastFixShowsNoFlight() {
        var train = flight(speed: 80, altitude: 200)
        XCTAssertFalse(train.hasSeenFlight)
        train.record(fix(after: 1, speed: 200, altitude: 200))
        XCTAssertFalse(train.hasSeenFlight)
    }

    func testSparseWrongSpeedsShowNoFlight() {
        // 170 m/s every five seconds, between fixes without a valid speed.
        var instruments = FlightInstruments()
        for second in stride(from: -120.0, through: 0, by: 1) {
            let speed = second.truncatingRemainder(dividingBy: 5) == 0 ? 170.0 : -1
            instruments.record(fix(after: second, speed: speed, altitude: 300))
        }
        XCTAssertFalse(instruments.hasSeenFlight)
    }

    func testFastAndHighShowsAFlight() {
        XCTAssertTrue(flight(speed: 110, altitude: 4_500).hasSeenFlight)
        XCTAssertFalse(flight(speed: 95, altitude: 4_500).hasSeenFlight)
        XCTAssertFalse(flight(speed: 110, altitude: 3_800).hasSeenFlight)
        XCTAssertTrue(flight(speed: 55, altitude: 6_100).hasSeenFlight)
        XCTAssertFalse(flight(speed: 55, altitude: 5_900).hasSeenFlight)
        XCTAssertFalse(flight(speed: 45, altitude: 6_100).hasSeenFlight)
    }

    func testAClimbSteeperThanAnyRoadShowsAFlight() {
        XCTAssertTrue(flight(speed: 80, altitude: 900, climb: 12).hasSeenFlight)
        XCTAssertTrue(flight(speed: 55, altitude: 900, climb: 5.5).hasSeenFlight)
        // Too slow for the rule, too shallow for the speed, or too little at any speed.
        XCTAssertFalse(flight(speed: 45, altitude: 900, climb: 8).hasSeenFlight)
        XCTAssertFalse(flight(speed: 100, altitude: 900, climb: 7.5).hasSeenFlight)
        XCTAssertFalse(flight(speed: 55, altitude: 900, climb: 4.5).hasSeenFlight)
        // Altitudes that say they may be off by more than 30 m count for no climb.
        XCTAssertFalse(flight(speed: 80, altitude: 900, climb: 12, verticalAccuracy: 40).hasSeenFlight)
    }

    func testAnAltitudeCatchingUpAfterATunnelIsNoClimb() {
        // A train at 300 km/h up a 4 % grade, whose GPS altitude leaves a tunnel 130 m low and
        // catches up within ten seconds, while it says that it may be off by 60 m.
        XCTAssertFalse(train(catchingUp: 130, accuracyWhileOff: 60).hasSeenFlight)
        // The same with 100 m, the most that an altitude claiming 5 m may be off by.
        XCTAssertFalse(train(catchingUp: 100, accuracyWhileOff: 5).hasSeenFlight)
    }

    /// Two minutes of a train at 300 km/h up a 4 % grade, whose altitude is `metres` low until a
    /// minute before `now` and then catches up within ten seconds.
    private func train(catchingUp metres: Double, accuracyWhileOff: Double) -> FlightInstruments {
        var instruments = FlightInstruments()
        for second in stride(from: -120.0, through: 0, by: 1) {
            let error = metres * min(max((-50 - second) / 10, 0), 1)
            instruments.record(fix(
                after: second,
                speed: 83.3,
                altitude: 1_000 + 3.33 * second - error,
                verticalAccuracy: error > 0 ? accuracyWhileOff : 5
            ))
        }
        return instruments
    }

    func testOneAltitudeThatJumpsIsNoClimb() {
        // A car at 252 km/h on a level road, whose newest fix jumps 1,000 m: the slope alone would
        // read a climb, which the thirds of the window do not show.
        var car = flight(from: -29, speed: 70, altitude: 300)
        car.record(fix(after: 1, speed: 70, altitude: 1_300))
        XCTAssertFalse(car.showsFlight(at: now.addingTimeInterval(1)))
        XCTAssertTrue(flight(speed: 70, altitude: 900, climb: 6.1).showsFlight(at: now))
        // Nor does an altitude that steps up and stays: it looks like a climb only while the step
        // is in the middle third of the window, which is shorter than the hold.
        var stepped = FlightInstruments()
        for second in stride(from: -120.0, through: 0, by: 1) {
            stepped.record(fix(after: second, speed: 70, altitude: second < -60 ? 300 : 1_300))
        }
        XCTAssertFalse(stepped.hasSeenFlight)
    }

    func testAGapStartsTheHoldAgain() {
        // 25 seconds of an airliner's speed, a gap of 7 seconds, and 15 more: 20 seconds of
        // evidence, but not without a break.
        var instruments = FlightInstruments()
        let seconds = Array(stride(from: -47.0, through: -22, by: 1)) + Array(stride(from: -15.0, through: 0, by: 1))
        for second in seconds {
            instruments.record(fix(after: second, speed: 152, altitude: 300))
        }
        XCTAssertFalse(instruments.hasSeenFlight)
        // Twenty seconds after the gap, with no gap longer than a speed stays current.
        instruments.record(fix(after: 5, speed: 152, altitude: 300))
        XCTAssertTrue(instruments.hasSeenFlight)
    }

    func testAFlightOnceSeenStaysSeen() {
        var instruments = flight()
        for second in stride(from: 1.0, through: 40, by: 1) {
            instruments.record(fix(after: second, speed: 5, altitude: 100))
        }
        XCTAssertFalse(instruments.showsFlight(at: now.addingTimeInterval(40)))
        XCTAssertTrue(instruments.hasSeenFlight)
        XCTAssertFalse(FlightInstruments().hasSeenFlight)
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
