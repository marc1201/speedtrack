import XCTest
@testable import SpeedTrack

final class RouteTrackTests: XCTestCase {
    /// A point `step` thousandths of a degree north of the equator, about 111 m apart, at a speed
    /// and altitude that tell the points apart.
    private func point(_ step: Int) -> RouteTrack.Point {
        RouteTrack.Point(
            position: GeoPoint(latitude: Double(step) / 1_000, longitude: 0),
            speed: Double(step),
            altitude: Double(step) * 10
        )
    }

    private func recording(_ steps: ClosedRange<Int>, into route: inout RouteTrack) {
        for step in steps {
            route.record(point(step), accuracy: 5)
        }
    }

    private func at(_ latitude: Double) -> RouteTrack.Point {
        RouteTrack.Point(position: GeoPoint(latitude: latitude, longitude: 0), speed: nil, altitude: nil)
    }

    func testNothingIsRecordedBeforeStartOrWhilePaused() {
        var route = RouteTrack()
        recording(0...3, into: &route)
        XCTAssertEqual(route.state, .off)
        XCTAssertTrue(route.segments.isEmpty)

        route.start()
        recording(0...1, into: &route)
        route.pause()
        recording(2...3, into: &route)
        XCTAssertEqual(route.state, .paused)
        XCTAssertEqual(route.segments, [[point(0), point(1)]])
    }

    func testAPauseLeavesAGapTheLineDoesNotCross() {
        var route = RouteTrack()
        route.start()
        recording(0...1, into: &route)
        route.pause()
        route.resume()
        XCTAssertEqual(route.state, .recording)
        recording(5...6, into: &route)
        XCTAssertEqual(route.segments, [[point(0), point(1)], [point(5), point(6)]])
    }

    func testAPauseWithoutPointsBeforeItAddsNoEmptyStretch() {
        var route = RouteTrack()
        route.start()
        route.pause()
        route.resume()
        recording(0...1, into: &route)
        XCTAssertEqual(route.segments, [[point(0), point(1)]])
    }

    func testStopRemovesThePathAndStartBeginsAnew() {
        var route = RouteTrack()
        route.start()
        recording(0...2, into: &route)
        let revision = route.revision
        route.stop()
        XCTAssertEqual(route.state, .off)
        XCTAssertTrue(route.segments.isEmpty)
        XCTAssertGreaterThan(route.revision, revision)

        route.start()
        recording(7...7, into: &route)
        XCTAssertEqual(route.segments, [[point(7)]])
    }

    func testPoorAndInvalidFixesAreLeftOut() {
        var route = RouteTrack()
        route.start()
        route.record(point(0), accuracy: RouteTrack.worstAccuracy)
        route.record(point(1), accuracy: RouteTrack.worstAccuracy + 1)
        route.record(point(2), accuracy: -1)
        route.record(point(3), accuracy: 0)
        XCTAssertEqual(route.segments, [[point(0)]])
    }

    func testAFixCloserThanTheStepIsLeftOut() {
        var route = RouteTrack()
        route.start()
        route.record(at(0), accuracy: 5)
        // 0.00008° is about 9 m, 0.0001° about 11 m.
        route.record(at(0.00008), accuracy: 5)
        route.record(at(0.0001), accuracy: 5)
        XCTAssertEqual(route.segments.first?.count, 2)
    }

    func testEachPointKeepsItsSpeedAndAltitude() {
        var route = RouteTrack()
        route.start()
        route.record(RouteTrack.Point(position: GeoPoint(latitude: 0, longitude: 0), speed: 250, altitude: 10_000), accuracy: 5)
        route.record(RouteTrack.Point(position: GeoPoint(latitude: 0.01, longitude: 0), speed: nil, altitude: nil), accuracy: 5)
        XCTAssertEqual(route.segments.first?.map(\.speed), [250, nil])
        XCTAssertEqual(route.segments.first?.map(\.altitude), [10_000, nil])
    }

    func testTheRevisionMovesOnlyWhenThePathChanges() {
        var route = RouteTrack()
        route.start()
        route.record(point(0), accuracy: 5)
        let revision = route.revision
        route.record(point(0), accuracy: 5)
        route.pause()
        route.resume()
        XCTAssertEqual(route.revision, revision)
        route.record(point(1), accuracy: 5)
        XCTAssertEqual(route.revision, revision + 1)
    }

    func testALongPathIsThinnedButKeepsItsEnds() {
        var route = RouteTrack()
        route.start()
        recording(0...99, into: &route)
        route.pause()
        route.resume()
        recording(200...(200 + RouteTrack.pointLimit - 100), into: &route)
        let count = route.segments.reduce(0) { $0 + $1.count }
        XCTAssertLessThanOrEqual(count, RouteTrack.pointLimit)
        XCTAssertGreaterThan(count, RouteTrack.pointLimit / 2 - 2)
        XCTAssertEqual(route.segments.count, 2)
        XCTAssertEqual(route.segments[0].first, point(0))
        XCTAssertEqual(route.segments[0].last, point(99))
        XCTAssertEqual(route.segments[1].first, point(200))
        XCTAssertEqual(route.segments[1].last, point(200 + RouteTrack.pointLimit - 100))
    }

    func testDistanceAlongTheSurface() {
        let equator = GeoPoint(latitude: 0, longitude: 0)
        XCTAssertEqual(equator.distance(to: GeoPoint(latitude: 1, longitude: 0)), 111_195, accuracy: 1)
        XCTAssertEqual(equator.distance(to: equator), 0)
        // Across the 180° meridian the short way.
        let west = GeoPoint(latitude: 0, longitude: 179.9995)
        let east = GeoPoint(latitude: 0, longitude: -179.9995)
        XCTAssertEqual(west.distance(to: east), 111, accuracy: 1)
    }
}
