import XCTest
@testable import SpeedTrack

/// The golden vectors of TravelInstruments, spec/TravelInstruments.json, which the Kotlin port in
/// android/logic must match: the cases of TravelInstrumentsTests, every branch, and the edges of
/// each, on synthetic fixes whose times are offsets from a start, 1,000 seconds after 2001 began
/// unless a case names another. The file holds a fix as an array: its time in seconds since 2001,
/// the raw speed, whether the device is still, the altitude, its vertical accuracy, the course and
/// the course's accuracy. Labels for a locale use en_US, en_GB, de_DE and fr_FR, with negative
/// numbers only in en_US and de_DE. A time that is not a number is only kept or compared for
/// equality here: whether it is <= another, Apple's Foundation may answer otherwise than the box's,
/// so TravelInstrumentsTest.kt holds what the box gave. VectorSupport.swift says how the vectors are
/// written and checked.
final class TravelInstrumentsVectorTests: XCTestCase {
    /// A fix `after` seconds from the case's start, by default of a plane flying east at 250 m/s
    /// and 10,000 m, as in TravelInstrumentsTests.
    private struct Fix {
        var after: TimeInterval = 0
        var speed: Double = 250
        var still = false
        var altitude: Double = 10_000
        var verticalAccuracy: Double = 10
        var course: Double = 90
        var courseAccuracy: Double = 1
    }

    /// One call on the instruments, at a time in seconds after the case's start.
    private enum Step {
        case record(Fix)
        case shown(after: TimeInterval, unit: SpeedUnit = .kilometersPerHour, locale: String = "en_US")
        /// The fixes the instruments keep.
        case samples
    }

    private let start: Double = 1_000

    private func date(_ after: TimeInterval, from start: Double) -> Date {
        Date(timeIntervalSinceReferenceDate: start).addingTimeInterval(after)
    }

    /// The offset from `start` of the first time after `start + after` that a Double holds: adding
    /// it to `start` gives that time exactly, where adding `after.nextUp` would round to `after`.
    private func nextUp(_ after: TimeInterval) -> TimeInterval {
        (start + after).nextUp - start
    }

    /// The offset from `start` of the last time before `start + after` that a Double holds.
    private func nextDown(_ after: TimeInterval) -> TimeInterval {
        (start + after).nextDown - start
    }

    private func sample(_ fix: Fix, from start: Double) -> TravelInstruments.Sample {
        TravelInstruments.Sample(
            SpeedReading(rawSpeed: fix.speed, measuredAt: date(fix.after, from: start), deviceIsStill: fix.still),
            altitude: fix.altitude,
            verticalAccuracy: fix.verticalAccuracy,
            course: fix.course,
            courseAccuracy: fix.courseAccuracy
        )
    }

    /// A fix as the file holds it.
    private func value(_ fix: Fix, from start: Double) -> SpecValue {
        [
            date(fix.after, from: start).timeIntervalSinceReferenceDate.spec, fix.speed.spec, fix.still.spec,
            fix.altitude.spec, fix.verticalAccuracy.spec, fix.course.spec, fix.courseAccuracy.spec,
        ]
    }

    private func value(_ sample: TravelInstruments.Sample) -> SpecValue {
        [
            "measuredAt": sample.measuredAt.timeIntervalSinceReferenceDate.spec, "speed": sample.speed.spec,
            "altitude": sample.altitude.spec, "course": sample.course.spec,
        ]
    }

    /// The labels, those formatted for a locale with plain spaces.
    private func value(_ shown: TravelInstruments.Shown) -> SpecValue {
        [
            "direction": shown.direction.spec, "course": shown.course.spec,
            "directionIsCurrent": shown.directionIsCurrent.spec, "altitude": normalizedSpaces(shown.altitude).spec,
            "altitudeIsCurrent": shown.altitudeIsCurrent.spec, "climb": normalizedSpaces(shown.climb).spec,
            "speedChange": shown.speedChange.spec, "speedChangePeriod": shown.speedChangePeriod.spec,
        ]
    }

    /// One fix a second from `from` to 0, which ends at `speed` and `altitude`, climbing and
    /// speeding up at steady rates per second, as TravelInstrumentsTests' flight. By default it
    /// spans 40 seconds, more than the window.
    private func flight(
        from first: TimeInterval = -40,
        speed: Double = 250,
        altitude: Double = 10_000,
        climb: Double = 0,
        acceleration: Double = 0
    ) -> [Step] {
        stride(from: first, through: 0, by: 1).map { second -> Step in
            .record(Fix(after: second, speed: speed + acceleration * second, altitude: altitude + climb * second))
        }
    }

    func testVectors() throws {
        var spec = Spec("TravelInstruments")
        spec.add("the constants and what shows before anything is known", call: "constants", input: [:], output: [
            "window": TravelInstruments.window.spec, "minimumSpan": TravelInstruments.minimumSpan.spec,
            "levelClimb": TravelInstruments.levelClimb.spec, "steadyChange": TravelInstruments.steadyChange.spec,
            "shown": value(TravelInstruments.Shown()),
        ])

        // MARK: - Samples

        /// The sample each fix makes.
        func samples(_ name: String, _ fixes: [Fix]) {
            spec.add(name, call: "sample", input: ["fixes": .array(fixes.map { value($0, from: start) })],
                     output: ["samples": .array(fixes.map { value(sample($0, from: start)) })])
        }
        samples("a fix keeps its time, speed, altitude and course", [
            Fix(), Fix(after: -12.5, speed: 30.5, altitude: -12.4),
        ])
        samples("a sample's altitude needs a positive vertical accuracy and a finite value", [
            Fix(verticalAccuracy: 0), Fix(verticalAccuracy: -0.0), Fix(verticalAccuracy: -1),
            Fix(verticalAccuracy: .nan), Fix(verticalAccuracy: .leastNonzeroMagnitude),
            Fix(verticalAccuracy: .infinity), Fix(altitude: .nan), Fix(altitude: .infinity), Fix(altitude: -.infinity),
            Fix(altitude: -0.0),
            Fix(altitude: -430.5), Fix(altitude: 1e300),
        ])
        samples("a course needs a speed of walking pace", [
            Fix(speed: 1), Fix(speed: (1.0).nextDown), Fix(speed: 0.5), Fix(speed: 0), Fix(speed: -0.0),
            Fix(speed: -1), Fix(speed: .nan), Fix(speed: .infinity), Fix(speed: 0.6, still: true),
            Fix(speed: 1, still: true), Fix(speed: 30, still: true),
        ])
        samples("a course needs a finite value of zero or more and an accuracy of zero or more", [
            Fix(course: 0), Fix(course: -0.0), Fix(course: -1), Fix(course: -0.5), Fix(course: .nan),
            Fix(course: .infinity), Fix(course: -.infinity), Fix(courseAccuracy: 0), Fix(courseAccuracy: -0.0),
            Fix(courseAccuracy: -1), Fix(courseAccuracy: .nan), Fix(courseAccuracy: .infinity),
        ])
        samples("a course beyond a turn keeps its remainder", [
            Fix(course: 359.99999999999994), Fix(course: 360), Fix(course: 360.5), Fix(course: 720.5),
            Fix(course: 3_690.25), Fix(course: 1e17), Fix(course: 1e300), Fix(course: .greatestFiniteMagnitude),
        ])
        samples("a time that is not a number is kept as it is", [Fix(after: .nan)])

        // MARK: - One fix

        /// Each fix on its own instruments, shown at its own time.
        func oneFix(_ name: String, unit: SpeedUnit = .kilometersPerHour, locale identifier: String = "en_US",
                    _ fixes: [Fix]) {
            let shown = fixes.map { fix -> SpecValue in
                var instruments = TravelInstruments()
                instruments.record(sample(fix, from: start))
                return value(instruments.shown(in: unit, at: date(fix.after, from: start),
                                               locale: Locale(identifier: identifier)))
            }
            spec.add(name, call: "oneFix",
                     input: [
                         "unit": unit.rawValue.spec, "locale": identifier.spec,
                         "fixes": .array(fixes.map { value($0, from: start) }),
                     ],
                     output: ["shown": .array(shown)])
        }
        let points: [Double] = [0, 22.4, 22.5, 90, 181, 247.4, 247.6, 315, 359.6]
        oneFix("the direction names the nearest of eight points", points.map { Fix(course: $0) })
        let boundaries: [Double] = [
            (22.5).nextDown, (67.5).nextDown, 67.5, (112.5).nextDown, 112.5, (157.5).nextDown, 157.5, (202.5).nextDown,
            202.5, (247.5).nextDown, 247.5, (292.5).nextDown, 292.5, (337.5).nextDown, 337.5, 359.99999999999994,
        ]
        oneFix("each point begins half way to the one before", boundaries.map { Fix(course: $0) })
        let halves: [Double] = [0.49999999999999994, 0.5, 89.5, 90.5, 180.5, 359.49999999999994, 359.5]
        oneFix("the degrees round half away from zero, and 360 is 0", halves.map { Fix(course: $0) })
        let turns: [Double] = [-0.0, 360, 720.5, 3_690.25, 1e17, 1e300, .greatestFiniteMagnitude]
        oneFix("a course beyond a turn shows its remainder, and minus zero is north", turns.map { Fix(course: $0) })
        oneFix("no direction without a course or below walking pace", [
            Fix(course: -1), Fix(courseAccuracy: -1), Fix(speed: 0.5), Fix(speed: -1), Fix(course: .nan),
            Fix(course: .infinity), Fix(courseAccuracy: .nan), Fix(speed: (1.0).nextDown), Fix(speed: 0.6, still: true),
            Fix(speed: .nan),
        ])
        oneFix("walking pace and an accuracy of zero have a direction", [
            Fix(speed: 1), Fix(speed: 1, still: true), Fix(courseAccuracy: 0), Fix(courseAccuracy: -0.0),
            Fix(speed: 1, course: 225, courseAccuracy: 0),
        ])
        oneFix("only a valid altitude shows", [
            Fix(verticalAccuracy: 0), Fix(verticalAccuracy: -0.0), Fix(verticalAccuracy: -1),
            Fix(verticalAccuracy: .nan), Fix(verticalAccuracy: .leastNonzeroMagnitude),
            Fix(verticalAccuracy: .infinity), Fix(altitude: .nan), Fix(altitude: .infinity), Fix(altitude: -.infinity),
        ])
        // SpeedReading.json holds SpeedUnit's labels for many more values: these show that the unit and
        // the locale reach them.
        let altitudes: [Double] = [-0.0, 0.4, 12.5, 3_048, 10_972.8, 123_456.7]
        let belowZero: [Double] = [-0.4, -0.5, -12.5, -1_234.5]
        for identifier in ["en_US", "en_GB", "de_DE", "fr_FR"] {
            for unit in [SpeedUnit.kilometersPerHour, .milesPerHour] {
                oneFix("altitudes in \(unit.rawValue) in \(identifier)", unit: unit, locale: identifier,
                       (identifier == "en_US" ? altitudes : [12.5, 3_048, 123_456.7]).map { Fix(altitude: $0) })
            }
        }
        for identifier in ["en_US", "de_DE"] {
            for unit in [SpeedUnit.kilometersPerHour, .milesPerHour] {
                oneFix("altitudes below zero in \(unit.rawValue) in \(identifier)", unit: unit, locale: identifier,
                       belowZero.map { Fix(altitude: $0) })
            }
        }

        // MARK: - Steps

        /// One set of instruments given `steps` in order. The input holds each step and the output its
        /// result: null for a fix, the labels for a question, the fixes kept for `samples`.
        func steps(_ name: String, from start: Double = 1_000, _ steps: [Step]) {
            var instruments = TravelInstruments()
            var input: [SpecValue] = []
            var output: [SpecValue] = []
            for step in steps {
                switch step {
                case let .record(fix):
                    instruments.record(sample(fix, from: start))
                    input.append(["record": value(fix, from: start)])
                    output.append(.null)
                case let .shown(after, unit, identifier):
                    let now = date(after, from: start)
                    input.append(["shown": [
                        "at": now.timeIntervalSinceReferenceDate.spec, "unit": unit.rawValue.spec,
                        "locale": identifier.spec,
                    ]])
                    output.append(value(instruments.shown(in: unit, at: now, locale: Locale(identifier: identifier))))
                case .samples:
                    input.append(["samples": true])
                    output.append(.array(instruments.samples.map { value($0) }))
                }
            }
            spec.add(name, call: "steps", input: ["steps": .array(input)], output: ["steps": .array(output)])
        }

        steps("nothing recorded shows nothing", [
            .shown(after: 0), .shown(after: 0, unit: .milesPerHour),
            .shown(after: 0, unit: .minutesPerMile, locale: "de_DE"), .samples,
        ])
        steps("values turn grey after the speed's maximum age and go after the window", [
            .record(Fix()), .shown(after: 0), .shown(after: SpeedReading.maximumAge),
            .shown(after: nextUp(SpeedReading.maximumAge)), .shown(after: SpeedReading.maximumAge + 0.1),
            .shown(after: TravelInstruments.window), .shown(after: nextUp(TravelInstruments.window)),
            .shown(after: TravelInstruments.window + 0.1), .samples,
        ])
        steps("the altitude is in feet with miles and in metres otherwise", [
            .record(Fix(altitude: 10_970)),
        ] + SpeedUnit.allCases.map { Step.shown(after: 0, unit: $0) } + [
            .shown(after: 0, locale: "de_DE"), .shown(after: 0, unit: .milesPerHour, locale: "fr_FR"),
        ])
        steps("an altitude below sea level", [.record(Fix(altitude: -12.4)), .shown(after: 0)])
        steps("an invalid altitude leaves the last valid one", [
            .record(Fix(after: -1, altitude: 9_990)), .record(Fix(after: 0, altitude: 0, verticalAccuracy: -1)),
            .shown(after: 0), .shown(after: 4), .shown(after: 4.1), .shown(after: 29), .shown(after: 29.1), .samples,
        ])
        steps("a fix without a course leaves the last direction, which greys and goes", [
            .record(Fix(after: 0, course: 45)), .record(Fix(after: 1, course: -1)), .record(Fix(after: 2, speed: 0.5)),
            .shown(after: 2), .shown(after: 5), .shown(after: 5.1), .shown(after: 30), .shown(after: 30.1),
        ])

        steps("a climb is metres a second, or feet a minute with miles", flight(climb: 8) + [
            .shown(after: 0), .shown(after: 0, unit: .metersPerSecond), .shown(after: 0, unit: .milesPerHour),
            .shown(after: 0, unit: .minutesPerMile),
        ])
        steps("a descent is metres a second or feet a minute", flight(climb: -6) + [
            .shown(after: 0), .shown(after: 0, unit: .minutesPerMile),
        ])
        steps("a slow climb is level", flight(climb: 0.4) + [.shown(after: 0), .shown(after: 0, unit: .milesPerHour)])
        steps("a slow descent is level", flight(climb: -0.4) + [.shown(after: 0)])
        steps("exactly the level climb is a climb", flight(climb: TravelInstruments.levelClimb) + [
            .shown(after: 0), .shown(after: 0, unit: .milesPerHour),
        ])
        steps("exactly the level descent is a descent", flight(climb: -TravelInstruments.levelClimb) + [
            .shown(after: 0), .shown(after: 0, unit: .milesPerHour),
        ])
        steps("just under the level climb is level", [
            .record(Fix(after: -10, altitude: 10_000)), .record(Fix(after: -5, altitude: 10_002.5)),
            .record(Fix(after: 0, altitude: (10_005.0).nextDown)), .shown(after: 0),
        ])
        steps("three fixes at the level climb make a climb", [
            .record(Fix(after: -10, altitude: 10_000)), .record(Fix(after: -5, altitude: 10_002.5)),
            .record(Fix(after: 0, altitude: 10_005)), .shown(after: 0),
        ])
        steps("a climb on a half rounds away from zero", flight(climb: 2.5) + [
            .shown(after: 0), .shown(after: 0, unit: .milesPerHour),
        ])
        steps("a level altitude", flight() + [.shown(after: 0)])

        steps("a trend needs ten seconds", flight(from: -9, climb: 8) + [.shown(after: 0)])
        steps("a speed trend needs ten seconds", flight(from: -9, acceleration: 1) + [.shown(after: 0)])
        steps("ten seconds make a trend", flight(from: -10, climb: 8) + [.shown(after: 0)])
        steps("just under ten seconds make no trend", [
            .record(Fix(after: nextUp(-10), speed: 240, altitude: 9_920)),
            .record(Fix(after: -5, speed: 245, altitude: 9_960)),
            .record(Fix(after: 0, speed: 250, altitude: 10_000)), .shown(after: 0),
        ])
        steps("three fixes over ten seconds make a trend", [
            .record(Fix(after: -10, speed: 240, altitude: 9_920)), .record(Fix(after: -5, speed: 245, altitude: 9_960)),
            .record(Fix(after: 0, speed: 250, altitude: 10_000)), .shown(after: 0),
        ])
        steps("two fixes make no trend", [
            .record(Fix(after: -12, altitude: 9_904)), .record(Fix(after: 0, altitude: 10_000)), .shown(after: 0),
        ])
        steps("a trend needs a current fix", flight(climb: 8, acceleration: 0.1) + [
            .shown(after: SpeedReading.maximumAge), .shown(after: nextUp(SpeedReading.maximumAge)),
            .shown(after: SpeedReading.maximumAge + 0.1),
        ])
        steps("a fix leaves the trend once it is older than the window", [
            .record(Fix(after: -30, speed: 240, altitude: 10_000)),
            .record(Fix(after: -10, speed: 245, altitude: 10_100)),
            .record(Fix(after: 0, speed: 250, altitude: 10_200)), .shown(after: 0), .shown(after: 1), .samples,
        ])
        steps("the trend follows the fixes of the window as time goes on", [
            .record(Fix(after: -30, speed: 250, altitude: 10_000)),
            .record(Fix(after: -20, speed: 250, altitude: 10_000)),
            .record(Fix(after: -10, speed: 260, altitude: 10_200)),
            .record(Fix(after: -2, speed: 280, altitude: 10_300)),
            .record(Fix(after: 0, speed: 290, altitude: 10_330)), .shown(after: 0), .shown(after: 0.5),
            .shown(after: 3), .shown(after: 5),
        ])
        steps("fixes after the moment shown count as current", flight(climb: 8, acceleration: 0.1) + [
            .shown(after: -0.5), .shown(after: -10), .shown(after: -40),
        ])

        steps("the speed change is a minute's worth in the unit's speed", flight(acceleration: 25 / 3.6 / 60) +
            SpeedUnit.allCases.map { Step.shown(after: 0, unit: $0) })
        steps("a falling speed", flight(acceleration: -0.05) + [.shown(after: 0)])
        steps("a small change is steady", flight(acceleration: 0.5 / 60) + [.shown(after: 0)])
        steps("exactly the steady change is a change", [
            .record(Fix(after: -15, speed: 250)), .record(Fix(after: -7.5, speed: 250.125)),
            .record(Fix(after: 0, speed: 250.25)), .shown(after: 0), .shown(after: 0, unit: .metersPerSecond),
        ])
        steps("just under the steady change is steady", [
            .record(Fix(after: -15, speed: 250)), .record(Fix(after: -7.5, speed: 250.125)),
            .record(Fix(after: 0, speed: (250.25).nextDown)), .shown(after: 0),
        ])
        steps("exactly the steady change down is a change", [
            .record(Fix(after: -15, speed: 250.25)), .record(Fix(after: -7.5, speed: 250.125)),
            .record(Fix(after: 0, speed: 250)), .shown(after: 0),
        ])
        steps("a speed change on a half rounds as the speed does", flight(acceleration: 0.0625) +
            SpeedUnit.allCases.map { Step.shown(after: 0, unit: $0) })
        // abs() clears the sign of a NaN, which glibc's printf would show as "-nan".
        steps("speeds too large to average change by no number", [
            .record(Fix(after: -10, speed: 1e308)), .record(Fix(after: -5, speed: 1e308)),
            .record(Fix(after: 0, speed: 1e308)), .shown(after: 0), .shown(after: 0, unit: .metersPerSecond),
        ])
        steps("a speed change too large is infinite", [
            .record(Fix(after: -10, speed: 0)), .record(Fix(after: -5, speed: 0)), .record(Fix(after: 0, speed: 1e308)),
            .shown(after: 0), .shown(after: 0, unit: .milesPerHour),
        ])

        steps("only newer fixes within the window are kept", [
            .record(Fix(after: -40)), .record(Fix(after: 0)), .samples, .record(Fix(after: -1)),
            .record(Fix(after: 0, altitude: 0)), .samples, .shown(after: 0),
        ])
        steps("a fix exactly the window older is kept, and one older still is dropped", [
            .record(Fix(after: nextDown(-30), altitude: 9_000)), .record(Fix(after: -30, altitude: 9_500)),
            .record(Fix(after: 0)), .samples,
        ])
        /// One fix a second from `first` to 0, each as `make` gives it.
        func everySecond(from first: Double, _ make: (Double) -> Fix) -> [Step] {
            stride(from: first, through: 0, by: 1).map { Step.record(make($0)) }
        }
        let someWithoutSpeed = everySecond(from: -30) { second -> Fix in
            let speed: Double = Int(second) % 2 == 0 ? 250 + second / 10 : -1
            return Fix(after: second, speed: speed, altitude: 10_000 + 5 * second)
        }
        steps("fixes without a speed leave the trends to the others",
              someWithoutSpeed + [.shown(after: 0), .shown(after: 1)])
        let someWithoutAltitude = everySecond(from: -30) { second -> Fix in
            let verticalAccuracy: Double = Int(second) % 3 == 0 ? -1 : 10
            return Fix(after: second, speed: 250 + second / 10, altitude: 10_000 + 5 * second,
                       verticalAccuracy: verticalAccuracy)
        }
        steps("fixes without an altitude leave the trends to the others",
              someWithoutAltitude + [.shown(after: 0), .shown(after: 1)])
        let noSpeed = everySecond(from: -20) { second -> Fix in
            Fix(after: second, speed: -1, altitude: 10_000 + 3 * second)
        }
        steps("without a speed there is no direction and no speed trend", noSpeed + [.shown(after: 0)])
        let noAltitude = everySecond(from: -20) { second -> Fix in
            Fix(after: second, speed: 250 + second / 4, verticalAccuracy: -1)
        }
        steps("without an altitude there is no altitude and no climb", noAltitude + [.shown(after: 0)])
        let still = everySecond(from: -12) { second -> Fix in Fix(after: second, speed: 0.6, still: true, course: 180) }
        steps("a still device has no direction, and its standstill is a speed",
              still + [.shown(after: 0), .shown(after: 0, unit: .minutesPerKilometer)])

        // Fixes 0.35 to 4.85 seconds apart on a day in 2026, whose times round when the offsets are added.
        let offsets: [Double] = [-31.7, -27.25, -22.9, -18.05, -13.6, -9.15, -4.7, -0.35, 0]
        let rising: [Step] = offsets.enumerated().map { index, offset -> Step in
            let step = Double(index)
            let noise: Double = index % 2 == 0 ? 0.21 : -0.18
            return .record(Fix(after: offset, speed: 236.4 + 1.37 * step + noise, altitude: 9_871.3 + 6.1 * step * step,
                               course: 271.3 + step * 0.45))
        }
        steps("times in 2026 round as in Swift", from: 818_000_000.3, rising + [
            .shown(after: 0), .shown(after: 0.4), .shown(after: 4.65), .shown(after: 5.000_000_1),
            .shown(after: 0, unit: .milesPerHour, locale: "en_GB"), .samples,
        ])

        // Every unit in en_US; elsewhere the two whose labels the locale groups.
        for identifier in ["en_US", "en_GB", "de_DE", "fr_FR"] {
            let units = identifier == "en_US" ? SpeedUnit.allCases : [.kilometersPerHour, .milesPerHour]
            let climbing = flight(from: -12, altitude: 10_972.8, climb: 30, acceleration: 0.15)
            steps("a climbing flight in \(identifier)",
                  climbing + units.map { Step.shown(after: 0, unit: $0, locale: identifier) })
        }
        for identifier in ["en_US", "de_DE"] {
            steps("a descent below sea level in \(identifier)", flight(from: -12, altitude: -430.5, climb: -12.7) + [
                .shown(after: 0, locale: identifier), .shown(after: 0, unit: .milesPerHour, locale: identifier),
            ])
        }

        // MARK: - Equality

        /// Whether Swift takes the samples of each pair of fixes, and each pair of labels, as equal.
        func equality(_ name: String, samples pairs: [(Fix, Fix)],
                      shown: [(TravelInstruments.Shown, TravelInstruments.Shown)]) {
            spec.add(name, call: "equality",
                     input: [
                         "samples": .array(pairs.map {
                             SpecValue.array([value($0.0, from: start), value($0.1, from: start)])
                         }),
                         "shown": .array(shown.map { SpecValue.array([value($0.0), value($0.1)]) }),
                     ],
                     output: [
                         "samples": pairs.map { sample($0.0, from: start) == sample($0.1, from: start) }.spec,
                         "shown": shown.map { $0.0 == $0.1 }.spec,
                     ])
        }
        typealias Shown = TravelInstruments.Shown
        let current = Shown(direction: "E 90°", course: 90, directionIsCurrent: true, altitude: "10,000 m",
                            altitudeIsCurrent: true, climb: "Level", speedChange: "Steady", speedChangePeriod: "")
        var changed = [current, current, current, current, current, current, current, current]
        changed[0].direction = "E 91°"
        changed[1].course = 90.5
        changed[2].directionIsCurrent = false
        changed[3].altitude = "10,001 m"
        changed[4].altitudeIsCurrent = false
        changed[5].climb = "↑ 1 m/s"
        changed[6].speedChange = "↑ 4 km/h"
        changed[7].speedChangePeriod = "a minute"
        let shownPairs: [(Shown, Shown)] = [
            (Shown(), Shown()), (current, current), (Shown(course: -0.0), Shown(course: 0)),
            (Shown(course: nil), Shown(course: 0)),
        ] + changed.map { (current, $0) }
        equality("samples and labels are equal when their values are, as numbers", samples: [
            (Fix(), Fix()), (Fix(), Fix(after: 1)), (Fix(), Fix(speed: 251)), (Fix(), Fix(altitude: 10_001)),
            (Fix(), Fix(course: 91)), (Fix(course: -0.0), Fix(course: 0)), (Fix(course: 360), Fix(course: 0)),
            (Fix(altitude: -0.0), Fix(altitude: 0)), (Fix(speed: -0.0), Fix(speed: 0)),
            (Fix(speed: 0.6, still: true), Fix(speed: 0)), (Fix(verticalAccuracy: -1), Fix(altitude: .nan)),
            (Fix(verticalAccuracy: -1), Fix()), (Fix(course: -1), Fix()), (Fix(speed: -1), Fix(speed: .nan)),
            (Fix(after: .nan), Fix(after: .nan)),
        ], shown: shownPairs)
        try spec.finish()
    }
}
