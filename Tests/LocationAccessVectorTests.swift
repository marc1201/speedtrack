import XCTest
@testable import SpeedTrack

/// The golden vectors of LocationAccess.swift, spec/LocationAccess.json, which the Kotlin port in
/// android/logic must match: every case and its line, with the cases of LocationAccessTests, every
/// branch, and the edges of each. VectorSupport.swift says how they are written and checked.
final class LocationAccessVectorTests: XCTestCase {
    /// The reading a line is asked for: SpeedReading.unknown, which stands before the first fix, or
    /// one made from a raw speed measured at a time in seconds since 2001.
    private enum Reading {
        case unknown
        case raw(Double, at: Double, still: Bool = false)

        var speedReading: SpeedReading {
            switch self {
            case .unknown:
                return .unknown
            case let .raw(speed, at, still):
                return SpeedReading(
                    rawSpeed: speed, measuredAt: Date(timeIntervalSinceReferenceDate: at), deviceIsStill: still
                )
            }
        }

        var spec: SpecValue {
            switch self {
            case .unknown:
                return "unknown"
            case let .raw(speed, at, still):
                return ["rawSpeed": speed.spec, "measuredAt": at.spec, "deviceIsStill": still.spec]
            }
        }
    }

    /// Every case, in the order of the declaration, which the Kotlin enum keeps. LocationAccess is
    /// not CaseIterable, so a new case has to be listed here: the switch in testVectors stops
    /// compiling until it has a line of its own.
    private let everyAccess: [LocationAccess] = [.undecided, .denied, .restricted, .approximate, .precise]

    func testVectors() throws {
        var spec = Spec("LocationAccess")
        spec.add("every case, in the order of the declaration", call: "cases", input: [:],
                 output: ["cases": everyAccess.map { String(describing: $0) }.spec])

        /// The line of `access` for each reading, asked at its time in seconds since 2001.
        func message(_ name: String, _ access: LocationAccess, _ queries: [(Reading, at: Double)]) {
            let asked = queries.map { query -> SpecValue in ["reading": query.0.spec, "at": query.at.spec] }
            let lines = queries.map { query in
                access.message(for: query.0.speedReading, at: Date(timeIntervalSinceReferenceDate: query.at))
            }
            spec.add(name, call: "message",
                     input: ["access": String(describing: access).spec, "queries": .array(asked)],
                     output: ["messages": lines.spec])
        }

        // The moment LocationAccessTests asks at.
        let now = 1_000.0
        /// A fix measured `age` seconds before now and asked at now, as LocationAccessTests makes it.
        func fix(_ speed: Double, age: TimeInterval, still: Bool = false) -> (Reading, at: Double) {
            (.raw(speed, at: now - age, still: still), now)
        }
        let maximumAge = SpeedReading.maximumAge
        let locationMaximumAge = SpeedReading.locationMaximumAge

        // Permission comes first: only precise access follows the reading. These are the readings of
        // LocationAccessTests and an old one, which give precise access each of its three lines.
        let everyKind: [(Reading, at: Double)] = [fix(10, age: 0), fix(-1, age: 0), fix(10, age: 31), (.unknown, now)]
        for access in everyAccess {
            let name: String
            switch access {
            case .undecided: name = "undecided waits for permission, whatever the reading"
            case .denied: name = "denied sends the user to Settings, whatever the reading"
            case .restricted: name = "restricted gives no instruction, whatever the reading"
            case .approximate: name = "approximate asks for Precise Location, whatever the reading"
            case .precise: name = "precise access follows the reading"
            }
            message(name, access, everyKind)
        }

        message("a fresh speed has location and speed", .precise, [fix(10, age: 0)])
        message("a valid zero is a speed, though a pace shows none", .precise, [fix(0, age: 0)])
        message("a fix without a speed is location only", .precise, [fix(-1, age: 0)])
        // The ages of LocationAccessTests, then the last double that is still in time and the first
        // that is not.
        message("a speed stops counting before the location does", .precise, [
            fix(10, age: maximumAge), fix(10, age: maximumAge + 0.1),
            (.raw(10, at: now), now + maximumAge), (.raw(10, at: now), (now + maximumAge).nextUp),
        ])
        message("a location counts for thirty seconds", .precise, [
            fix(-1, age: locationMaximumAge), fix(-1, age: locationMaximumAge + 0.1),
            (.raw(-1, at: now), now + locationMaximumAge), (.raw(-1, at: now), (now + locationMaximumAge).nextUp),
        ])
        message("an old speed is no location", .precise, [fix(10, age: locationMaximumAge + 0.1)])
        message("no reading yet is still looking", .precise, [(.unknown, now)])
        message("a low speed on a still device is a speed", .precise, [fix(0.6, age: 0, still: true)])
        message("minus zero is a speed, on a still device too", .precise, [
            fix(-0.0, age: 0), fix(-0.0, age: 0, still: true),
        ])
        message("a speed that is not a number or infinite is none", .precise, [
            fix(.nan, age: 0), fix(.infinity, age: 0), fix(-.infinity, age: 0),
        ])
        message("a fix from the future counts as a fresh one", .precise, [
            (.raw(10, at: now), now - 10), (.raw(-1, at: now), now - 10),
        ])
        message("a time that is not a number is neither current nor placed", .precise, [
            (.raw(10, at: now), .nan), (.raw(10, at: .nan), now),
        ])
        message("a fix infinitely old is no location, and one infinitely ahead is current", .precise, [
            (.raw(10, at: -.infinity), now), (.raw(10, at: now), .infinity),
            (.raw(10, at: .infinity), now), (.raw(10, at: now), -.infinity),
        ])
        let distantPast = Date.distantPast.timeIntervalSinceReferenceDate
        message("the unknown reading is a location only at its own distant time", .precise, [
            (.unknown, distantPast), (.unknown, distantPast + locationMaximumAge),
            (.unknown, (distantPast + locationMaximumAge).nextUp),
        ])
        // In December 2026 a time in seconds since 2001 moves in steps of about a ten-millionth of a
        // second, so an age there is rounded: these are exactly 5 and 30 seconds, which still count,
        // and just over 5.1 and 30.1.
        let flight = Reading.raw(241.666_666_666_666_66, at: 818_496_000.3)
        message("a fix of December 2026 at its limits and just past them", .precise, [
            (flight, 818_496_005.3), (flight, 818_496_005.4), (flight, 818_496_030.3), (flight, 818_496_030.4),
        ])
        try spec.finish()
    }
}
