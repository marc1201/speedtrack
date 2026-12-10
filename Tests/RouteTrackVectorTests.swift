import XCTest
@testable import SpeedTrack

/// The golden vectors of RouteTrack.swift, spec/RouteTrack.json, which the Kotlin port in
/// android/logic must match: RouteTrack with the cases of RouteTrackTests, every branch and the
/// edges of each, and GeoPoint's distance. VectorSupport.swift says how they are written and
/// checked.
final class RouteTrackVectorTests: XCTestCase {
    private typealias Step = RouteVectors.Step

    private let start = 818_000_000.0

    private func at(_ latitude: Double, _ longitude: Double = 0, speed: Double? = nil, altitude: Double? = nil)
        -> RouteTrack.Point {
        RouteTrack.Point(position: GeoPoint(latitude: latitude, longitude: longitude), speed: speed, altitude: altitude)
    }

    /// A fix of `RouteVectors.stepPoint(step)` within 5 m, as RouteTrackTests records its points.
    private func fix(_ step: Int) -> Step {
        .record(RouteVectors.stepPoint(step), accuracy: 5)
    }

    func testVectors() throws {
        var spec = Spec("RouteTrack")
        spec.add("the constants", call: "constants", input: [:], output: [
            "worstAccuracy": RouteTrack.worstAccuracy.spec, "minimumStep": RouteTrack.minimumStep.spec,
            "pointLimit": RouteTrack.pointLimit.spec,
        ])

        /// Metres between pairs of points, which go through sin, cos and asin and so may differ in
        /// their last bits.
        func distances(_ name: String, _ pairs: [(GeoPoint, GeoPoint)]) {
            spec.add(
                name, call: "distance",
                input: ["pairs": .array(pairs.map { pair -> SpecValue in
                    [RouteVectors.value(pair.0), RouteVectors.value(pair.1)]
                })],
                output: ["distances": pairs.map { $0.0.distance(to: $0.1) }.spec],
                tolerance: 1e-9
            )
        }
        let equator = GeoPoint(latitude: 0, longitude: 0)
        let lisbon = GeoPoint(latitude: 38.7223, longitude: -9.1393)
        let porto = GeoPoint(latitude: 41.1579, longitude: -8.6291)
        distances("distances along the surface", [
            (equator, GeoPoint(latitude: 1, longitude: 0)), (equator, equator),
            // Across the 180° meridian the short way.
            (GeoPoint(latitude: 0, longitude: 179.9995), GeoPoint(latitude: 0, longitude: -179.9995)),
            // About 9 m, 11 m and 5.6 m.
            (equator, GeoPoint(latitude: 0.00008, longitude: 0)), (equator, GeoPoint(latitude: 0.0001, longitude: 0)),
            (equator, GeoPoint(latitude: 0.00005, longitude: 0)),
            (lisbon, porto), (porto, lisbon),
            // A degree east is shorter in the north, and the south works alike.
            (GeoPoint(latitude: 60, longitude: 10), GeoPoint(latitude: 60, longitude: 11)),
            (GeoPoint(latitude: -33.9, longitude: 18.4), GeoPoint(latitude: -34, longitude: 18.5)),
        ])
        distances("distances at the edges", [
            // The antipode, and pole to pole, are half the world.
            (equator, GeoPoint(latitude: 0, longitude: 180)),
            (GeoPoint(latitude: 90, longitude: 0), GeoPoint(latitude: -90, longitude: 0)),
            // The pole is one point, and so is a place named twice, give or take the bits of pi.
            (GeoPoint(latitude: 90, longitude: 0), GeoPoint(latitude: 90, longitude: 180)),
            (GeoPoint(latitude: 0, longitude: 190), GeoPoint(latitude: 0, longitude: -170)),
            (GeoPoint(latitude: -0.0, longitude: -0.0), equator),
            // Not a number, or infinite, is half the world away, because min(1, nan) is 1.
            (GeoPoint(latitude: .nan, longitude: 0), equator), (equator, GeoPoint(latitude: 0, longitude: .nan)),
            (GeoPoint(latitude: .infinity, longitude: 0), equator),
            (equator, GeoPoint(latitude: 0, longitude: -.infinity)),
        ])

        /// One route given `steps` in order: a new one, or one made from a finished path, given as
        /// points or as ranges of `RouteVectors.stepPoint`.
        func route(_ name: String, finished: [[RouteTrack.Point]]? = nil, finishedSteps: [ClosedRange<Int>]? = nil,
                   _ steps: [Step]) {
            var route = RouteTrack()
            var input: [(String, SpecValue)] = []
            if let finished {
                route = RouteTrack(finished: finished)
                input.append(("finished", RouteVectors.value(finished)))
            }
            if let finishedSteps {
                route = RouteTrack(finished: finishedSteps.map { $0.map { RouteVectors.stepPoint($0) } })
                input.append(("finishedSteps", .array(finishedSteps.map { RouteVectors.value($0) })))
            }
            input.append(("steps", .array(steps.map { RouteVectors.input($0) })))
            var output: [SpecValue] = []
            for step in steps {
                output.append(RouteVectors.apply(step, to: &route))
            }
            spec.add(name, call: "steps", input: .object(input), output: ["steps": .array(output)])
        }

        route("nothing is recorded before start or while paused", [
            fix(0), fix(1), fix(2), fix(3), .state, .start(at: start), fix(0), fix(1), .pause, fix(2), fix(3), .state,
        ])
        route("a pause leaves a gap the line does not cross", [
            .start(at: start), fix(0), fix(1), .pause, .resume, .state, fix(5), fix(6), .state,
        ])
        route("a pause without points before it adds no empty stretch", [
            .start(at: start), .pause, .resume, fix(0), fix(1), .state,
        ])
        route("stop removes the path and start begins anew", [
            .start(at: start), fix(0), fix(1), fix(2), .state, .stop, .state, .start(at: start + 100), fix(7), .state,
        ])
        let worst = RouteTrack.worstAccuracy
        route("poor and invalid fixes are left out", [
            .start(at: start), .record(at(0), accuracy: worst), .record(at(0.001), accuracy: worst + 1),
            .record(at(0.002), accuracy: -1), .record(at(0.003), accuracy: 0),
            .record(at(0.004), accuracy: worst.nextUp),
            .record(at(0.005), accuracy: -0.0), .record(at(0.006), accuracy: .nan),
            .record(at(0.007), accuracy: .infinity), .record(at(0.008), accuracy: -.infinity),
            .record(at(0.009), accuracy: worst.nextDown), .record(at(0.01), accuracy: .leastNonzeroMagnitude), .state,
        ])
        route("a fix closer than the step to the last point is left out", [
            // 0.00008° is about 9 m and 0.0001° about 11 m, then the same place, then 9.985 m and
            // 10.019 m on.
            .start(at: start), .record(at(0), accuracy: 5), .record(at(0.00008), accuracy: 5),
            .record(at(0.0001), accuracy: 5), .record(at(0.0001), accuracy: 5), .record(at(0.0001898), accuracy: 5),
            .record(at(0.0001901), accuracy: 5), .state,
        ])
        route("the step counts from the last point kept, not the last fix", [
            .start(at: start), .record(at(0), accuracy: 5), .record(at(0.00005), accuracy: 5),
            .record(at(0.00008), accuracy: 5), .record(at(0.0001), accuracy: 5), .state,
        ])
        route("the first fix of a stretch is kept however close", [
            .start(at: start), .record(at(0), accuracy: 5), .record(at(0.001), accuracy: 5), .pause, .resume,
            .record(at(0.001), accuracy: 5), .record(at(0.00105), accuracy: 5), .state,
        ])
        route("each point keeps its speed and altitude", [
            .start(at: start), .record(at(0, speed: 250, altitude: 10_000), accuracy: 5),
            .record(at(0.01), accuracy: 5),
            .record(at(0.02, speed: .nan, altitude: -.infinity), accuracy: 5),
            .record(at(0.03, speed: -0.0, altitude: -0.0), accuracy: 5),
            .record(at(0.04, speed: -1, altitude: -430), accuracy: 5), .state,
        ])
        route("the revision moves only when the path changes", [
            .start(at: start), fix(0), .state, fix(0), .pause, .resume, .state, fix(1), .state, .stop, .state, .stop,
            .state, .start(at: start + 60), .state, .pause, .stop, .state,
        ])
        route("start, pause, resume and stop act only in their state", [
            .pause, .resume, .stop, .state, .start(at: start), .start(at: start + 50), .resume, .state, fix(0), .pause,
            .pause, .start(at: start + 99), .state, fix(1), .resume, .resume, .state,
        ])
        route("stop while paused removes the path", [.start(at: start), fix(0), fix(1), .pause, .stop, .state])
        route("every pause after points starts a stretch of its own", [
            .start(at: start), fix(0), fix(1), .pause, .resume, fix(5), .pause, .resume, fix(9), fix(10), .pause,
            .resume, .state,
        ])
        route("a pause right after another leaves one empty stretch", [
            .start(at: start), fix(0), fix(1), .pause, .resume, .pause, .resume, .state,
        ])
        route("single points in each stretch draw no line", [
            .start(at: start), fix(0), .pause, .resume, fix(5), .state,
        ])
        route("a fix that is not a number is kept, and so is the next, half the world away", [
            .start(at: start), .record(at(.nan), accuracy: 5), .record(at(0), accuracy: 5), .record(at(0), accuracy: 5),
            .record(at(0, .infinity), accuracy: 5), .record(at(0.00001, .infinity), accuracy: 5), .state,
        ])

        let limit = RouteTrack.pointLimit
        route("a long path is thinned but keeps its ends", [
            .start(at: start), .recordSteps(0...99), .pause, .resume, .recordSteps(200...(200 + limit - 100)), .runs,
            .recordSteps((201 + limit - 100)...(202 + limit - 100)), .runs,
        ])
        route("the limit itself is kept whole", [
            .start(at: start), .recordSteps(0...(limit - 1)), .runs, .recordSteps(limit...limit), .runs,
        ])
        route("thinning keeps stretches of one or two points whole", [
            .start(at: start), .recordSteps(0...0), .pause, .resume, .recordSteps(10...11), .pause, .resume,
            .recordSteps(20...22), .pause, .resume, .recordSteps(30...33), .pause, .resume,
            .recordSteps(100...(100 + limit - 10)), .runs,
        ])
        route("thinning again halves the older part again", [
            .start(at: start), .recordSteps(0...limit), .runs, .recordSteps((limit + 1)...(limit + limit / 2)), .runs,
        ])

        route("a finished path is drawn but not recorded", finished: [[at(0), at(0.001)], [at(0.005)]], [
            .state, fix(9), .pause, .resume, .stop, .state,
        ])
        route("a finished path keeps its empty stretches", finished: [[], [at(0), at(0.001)], []], [.state])
        route("an empty finished path has no line", finished: [], [.state, .start(at: start), .state])
        route("a finished path that starts is replaced", finished: [[at(0), at(0.001)]], [
            .start(at: start), .state, fix(5), fix(6), .state,
        ])
        // Start does not reset the count of points, so the first thinning comes early, once.
        route("a finished path counts towards the limit until the first thinning", finishedSteps: [0...(limit - 3)], [
            .runs, .start(at: start), .recordSteps(10_000...10_002), .state, .recordSteps(10_003...10_004), .state,
        ])
        route("a start keeps the fraction of its time", [.start(at: 818_000_000.123), .state, .stop, .state])

        func equality(_ name: String, _ pairs: [(RouteTrack.Point, RouteTrack.Point)]) {
            spec.add(
                name, call: "equality",
                input: ["pairs": .array(pairs.map { pair -> SpecValue in
                    [RouteVectors.value(pair.0), RouteVectors.value(pair.1)]
                })],
                output: ["equal": pairs.map { $0.0 == $0.1 }.spec]
            )
        }
        equality("points are equal when their fields are, as numbers", [
            (at(1, 2, speed: 3, altitude: 4), at(1, 2, speed: 3, altitude: 4)),
            (at(-0.0, 0, speed: 0, altitude: -0.0), at(0, -0.0, speed: -0.0, altitude: 0)),
            (at(1, 2), at(1, 2)), (at(1, 2), at(1, 2, speed: 0)), (at(1, 2, altitude: 0), at(1, 2)),
            (at(1, 2, speed: .nan), at(1, 2, speed: .nan)), (at(.nan, 2), at(.nan, 2)),
            (at(1, 2, altitude: .infinity), at(1, 2, altitude: .infinity)), (at(1, 2, speed: 3), at(1, 2, speed: 4)),
            (at(1, 2), at(1, 3)),
        ])
        try spec.finish()
    }
}

/// What RouteTrackVectorTests and JourneyVectorTests share: a RouteTrack driven by steps, and how
/// points and paths stand in the vector files. RouteVectors in android/logic's RouteTrackTest.kt
/// mirrors it.
enum RouteVectors {
    /// One call on a route, or a look at it.
    enum Step {
        case start(at: Double)
        case pause
        case resume
        case stop
        case record(RouteTrack.Point, accuracy: Double)
        /// `stepPoint(step)` for each step of the range in order, each within 5 m.
        case recordSteps(ClosedRange<Int>)
        /// The state, the start, the revision, whether there is a line, and every point.
        case state
        /// The revision, and the steps of each stretch's points as `runs`, for paths of `stepPoint`s
        /// too long to list.
        case runs
    }

    /// A point `step` thousandths of a degree north of the equator, about 111 m apart, at a speed
    /// and altitude that tell the points apart, as RouteTrackTests makes them.
    static func stepPoint(_ step: Int) -> RouteTrack.Point {
        RouteTrack.Point(
            position: GeoPoint(latitude: Double(step) / 1_000, longitude: 0), speed: Double(step),
            altitude: Double(step) * 10
        )
    }

    static func value(_ position: GeoPoint) -> SpecValue {
        [position.latitude.spec, position.longitude.spec]
    }

    static func value(_ point: RouteTrack.Point) -> SpecValue {
        ["position": value(point.position), "speed": point.speed.spec, "altitude": point.altitude.spec]
    }

    static func value(_ segments: [[RouteTrack.Point]]) -> SpecValue {
        .array(segments.map { stretch in .array(stretch.map { value($0) }) })
    }

    static func value(_ steps: ClosedRange<Int>) -> SpecValue {
        [steps.lowerBound.spec, steps.upperBound.spec]
    }

    static func state(_ route: RouteTrack) -> SpecValue {
        [
            "state": "\(route.state)".spec, "startedAt": route.startedAt.map(\.timeIntervalSinceReferenceDate).spec,
            "revision": route.revision.spec, "hasPath": route.hasPath.spec, "segments": value(route.segments),
        ]
    }

    /// The steps of a stretch of `stepPoint`s, read from their speeds, as runs of [first step,
    /// difference, count]: a thinned stretch in a few numbers, with nothing lost.
    static func runs(_ stretch: [RouteTrack.Point]) -> SpecValue {
        let steps = stretch.map { Int($0.speed!) }
        var runs: [SpecValue] = []
        var first = 0
        while first < steps.count {
            let difference = first + 1 < steps.count ? steps[first + 1] - steps[first] : 0
            var last = first
            while last + 1 < steps.count, steps[last + 1] - steps[last] == difference {
                last += 1
            }
            runs.append([steps[first].spec, difference.spec, (last - first + 1).spec])
            first = last + 1
        }
        return .array(runs)
    }

    /// A step as the input of a vector holds it.
    static func input(_ step: Step) -> SpecValue {
        switch step {
        case let .start(at): return ["start": at.spec]
        case .pause: return ["pause": true]
        case .resume: return ["resume": true]
        case .stop: return ["stop": true]
        case let .record(point, accuracy): return ["record": value(point), "accuracy": accuracy.spec]
        case let .recordSteps(steps): return ["recordSteps": value(steps)]
        case .state: return ["state": true]
        case .runs: return ["runs": true]
        }
    }

    /// Applies a step to `route`, and gives its output: null for a change, and what a look shows.
    static func apply(_ step: Step, to route: inout RouteTrack) -> SpecValue {
        switch step {
        case let .start(at):
            route.start(at: Date(timeIntervalSinceReferenceDate: at))
        case .pause:
            route.pause()
        case .resume:
            route.resume()
        case .stop:
            route.stop()
        case let .record(point, accuracy):
            route.record(point, accuracy: accuracy)
        case let .recordSteps(steps):
            for each in steps {
                route.record(stepPoint(each), accuracy: 5)
            }
        case .state:
            return state(route)
        case .runs:
            return ["revision": route.revision.spec, "runs": .array(route.segments.map { runs($0) })]
        }
        return .null
    }

    /// A route given steps, for a journey: a new one, or `start` given them.
    static func route(_ steps: [Step], from start: RouteTrack = RouteTrack()) -> RouteTrack {
        var route = start
        for step in steps {
            _ = apply(step, to: &route)
        }
        return route
    }
}
