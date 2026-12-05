import XCTest
@testable import SpeedTrack

final class JourneyTests: XCTestCase {
    private let start = Date(timeIntervalSince1970: 1_796_000_000)

    /// A point `step` thousandths of a degree north of the equator, about 111 m apart.
    private func point(_ step: Int, speed: Double? = nil) -> RouteTrack.Point {
        RouteTrack.Point(
            position: GeoPoint(latitude: Double(step) / 1_000, longitude: 0),
            speed: speed,
            altitude: Double(step) * 10
        )
    }

    /// Two stretches of two points each, with a pause between them.
    private func pausedRoute() -> RouteTrack {
        var route = RouteTrack()
        route.start(at: start)
        route.record(point(0, speed: 10), accuracy: 5)
        route.record(point(1, speed: 30), accuracy: 5)
        route.pause()
        route.resume()
        route.record(point(5, speed: 20), accuracy: 5)
        route.record(point(6), accuracy: 5)
        return route
    }

    private func temporaryDirectory() -> URL {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("journeys-\(UUID().uuidString)")
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        return directory
    }

    func testAJourneyNeedsALineToDraw() {
        var route = RouteTrack()
        XCTAssertNil(Journey(route: route, endedAt: start))
        route.start(at: start)
        XCTAssertNil(Journey(route: route, endedAt: start))
        route.record(point(0), accuracy: 5)
        XCTAssertNil(Journey(route: route, endedAt: start))
        route.record(point(1), accuracy: 5)
        XCTAssertNotNil(Journey(route: route, endedAt: start))
    }

    func testAJourneyKeepsTheStretchesAndWhenTrackingRan() throws {
        var route = pausedRoute()
        // A pause with nothing after it leaves an empty stretch, which is not kept.
        route.pause()
        route.resume()
        let end = start.addingTimeInterval(600)
        let journey = try XCTUnwrap(Journey(route: route, endedAt: end))
        XCTAssertEqual(journey.startedAt, start)
        XCTAssertEqual(journey.endedAt, end)
        XCTAssertEqual(journey.segments, [[point(0, speed: 10), point(1, speed: 30)], [point(5, speed: 20), point(6)]])
        XCTAssertEqual(journey.route.segments, journey.segments)
        XCTAssertEqual(journey.route.state, .off)
    }

    func testStoppingForgetsWhenTrackingStarted() {
        var route = pausedRoute()
        route.stop()
        XCTAssertNil(route.startedAt)
        XCTAssertFalse(route.hasPath)
    }

    func testTheDistanceLeavesOutThePauses() throws {
        let journey = try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start))
        // Two stretches of about 111 m each, and not the 445 m of the gap between them.
        XCTAssertEqual(journey.distance, 2 * 111.2, accuracy: 0.5)
    }

    func testTheTopSpeedIsTheFastestPoint() throws {
        XCTAssertEqual(try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start)).topSpeed, 30)

        var route = RouteTrack()
        route.start(at: start)
        route.record(point(0), accuracy: 5)
        route.record(point(1), accuracy: 5)
        XCTAssertNil(try XCTUnwrap(Journey(route: route, endedAt: start)).topSpeed)
    }

    func testTheAreaHoldsThePathAndIsNeverTooSmall() throws {
        var route = RouteTrack()
        route.start(at: start)
        route.record(point(0), accuracy: 5)
        route.record(point(20), accuracy: 5)
        let long = try XCTUnwrap(Journey(route: route, endedAt: start))
        XCTAssertEqual(long.area.south, 0, accuracy: 1e-9)
        XCTAssertEqual(long.area.north, 0.02, accuracy: 1e-9)
        // The path runs due north, so it is widened to the least span east to west.
        XCTAssertEqual(long.area.west, -Journey.minimumSpan / 2, accuracy: 1e-9)
        XCTAssertEqual(long.area.east, Journey.minimumSpan / 2, accuracy: 1e-9)

        // From 0 to 0.006 north, widened around its middle.
        let short = try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start))
        XCTAssertEqual(short.area.south, -0.002, accuracy: 1e-9)
        XCTAssertEqual(short.area.north, 0.008, accuracy: 1e-9)
    }

    func testTheSummaryFollowsTheUnit() throws {
        let journey = try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start))
        let locale = Locale(identifier: "en_US")
        XCTAssertEqual(journey.summary(in: .kilometersPerHour, locale: locale), "0.2 km, top speed 108 km/h")
        XCTAssertEqual(journey.summary(in: .minutesPerMile, locale: locale), "0.1 mi, top speed 67 mph")
        XCTAssertEqual(SpeedUnit.kilometersPerHour.distanceLabel(meters: 1_234_567, locale: locale), "1,235 km")
        XCTAssertEqual(
            SpeedUnit.kilometersPerHour.distanceLabel(meters: 12_345, locale: Locale(identifier: "de_DE")),
            "12,3 km"
        )
    }

    func testTheStoreKeepsJourneysNewestFirstAndDeletesThem() throws {
        let store = JourneyStore(directory: temporaryDirectory())
        XCTAssertEqual(store.load(), [])

        let older = try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start.addingTimeInterval(60)))
        var route = RouteTrack()
        route.start(at: start.addingTimeInterval(3_600))
        route.record(point(0, speed: 5), accuracy: 5)
        route.record(point(1), accuracy: 5)
        let newer = try XCTUnwrap(Journey(route: route, endedAt: start.addingTimeInterval(4_000)))
        try store.save(older)
        try store.save(newer)
        XCTAssertEqual(store.load(), [newer, older])

        try store.delete(older)
        XCTAssertEqual(store.load(), [newer])
        // A journey already gone counts as deleted.
        XCTAssertNoThrow(try store.delete(older))
    }

    func testTheStoreSkipsAFileItCannotRead() throws {
        let directory = temporaryDirectory()
        let store = JourneyStore(directory: directory)
        let journey = try XCTUnwrap(Journey(route: pausedRoute(), endedAt: start))
        try store.save(journey)
        try Data("not a journey".utf8).write(to: directory.appendingPathComponent("\(UUID().uuidString).json"))
        XCTAssertEqual(store.load(), [journey])
    }
}
