import XCTest
@testable import SpeedTrack

/// The golden vectors of MapZoom, spec/MapZoom.json, which the Kotlin port in android/logic must
/// match: the cases of MapZoomTests and MapZoomLevelTests, every branch, and the edges of each.
/// VectorSupport.swift says how they are written and checked.
final class MapZoomVectorTests: XCTestCase {
    private struct Fix {
        /// Metres per second.
        let speed: Double?
        var accuracy = 5.0
        var offline = false
    }

    private func kmh(_ kilometersPerHour: Double) -> Double {
        kilometersPerHour / 3.6
    }

    func testVectors() throws {
        var spec = Spec("MapZoom")
        spec.add("the constants", call: "constants", input: [:], output: [
            "steps": MapZoom.steps.spec, "travelTime": MapZoom.travelTime.spec,
            "stepInBelow": MapZoom.stepInBelow.spec, "accuracyFactor": MapZoom.accuracyFactor.spec,
            "offlineSpan": MapZoom.offlineSpan.spec,
        ])

        /// One MapZoom given `fixes` in order, with the span of each.
        func span(_ name: String, _ fixes: [Fix]) {
            var zoom = MapZoom()
            let spans = fixes.map { zoom.span(speed: $0.speed, accuracy: $0.accuracy, offline: $0.offline) }
            let input = fixes.map { fix -> SpecValue in
                ["speed": fix.speed.spec, "accuracy": fix.accuracy.spec, "offline": fix.offline.spec]
            }
            spec.add(name, call: "span", input: ["fixes": .array(input)], output: ["spans": spans.spec])
        }

        for kilometersPerHour in [0.0, 5, 100, 300, 900, 10_000] {
            span("a first fix at \(Int(kilometersPerHour)) km/h", [Fix(speed: kmh(kilometersPerHour))])
        }
        span("zooms out at once and back in only when clearly slower", [
            Fix(speed: kmh(200)), Fix(speed: kmh(110)), Fix(speed: kmh(90)), Fix(speed: kmh(130)),
        ])
        span("an unknown speed keeps the span", [Fix(speed: kmh(300)), Fix(speed: nil)])
        span("without internet the map shows the overview", [
            Fix(speed: kmh(100), offline: true), Fix(speed: kmh(100)),
        ])
        span("without internet a wider span stays", [Fix(speed: kmh(10_000), offline: true)])
        span("an approximate location fits on the map", [Fix(speed: nil, accuracy: 5_000)])
        span("an accurate fix keeps the step's span", [Fix(speed: 0, accuracy: 65)])
        span("the accuracy widens the span but keeps the step", [
            Fix(speed: kmh(300)), Fix(speed: nil, accuracy: 50_000), Fix(speed: nil),
        ])
        span("without internet an approximate location still shows the overview", [
            Fix(speed: nil, accuracy: 5_000, offline: true), Fix(speed: nil, accuracy: 50_000, offline: true),
        ])
        // No speed times 120 s is a step exactly, so these are the doubles around the boundaries.
        span("just under a step fits that step", [Fix(speed: 33.33333333333333)])
        span("just over a step takes the next", [Fix(speed: 33.333333333333336)])
        span("exactly 0.4 of the step steps in", [Fix(speed: kmh(200)), Fix(speed: 26.666666666666668)])
        span("just over 0.4 of the step stays", [Fix(speed: kmh(200)), Fix(speed: 26.66666666666667)])
        span("exactly 0.4 of a wide step steps in to the step that fits", [
            Fix(speed: kmh(900)), Fix(speed: 106.66666666666667),
        ])
        span("steps out several steps at once", [Fix(speed: 0), Fix(speed: kmh(900))])
        span("steps in several steps at once", [Fix(speed: kmh(10_000)), Fix(speed: 0)])
        span("a negative speed shows the closest span", [Fix(speed: kmh(300)), Fix(speed: -1)])
        span("a speed that is not a number shows the widest span", [Fix(speed: .nan)])
        span("an infinite speed shows the widest span", [Fix(speed: .infinity)])
        span("an accuracy that is not a number is passed over", [Fix(speed: kmh(100), accuracy: .nan)])
        span("an infinite accuracy is an infinite span", [Fix(speed: kmh(100), accuracy: .infinity)])
        span("a negative accuracy is passed over", [Fix(speed: kmh(100), accuracy: -1)])

        /// The zoom level, which goes through cos and log2 and so may differ in its last bits.
        func zoomLevel(_ name: String, span: Double, latitude: Double, points: Double) {
            spec.add(
                name, call: "zoomLevel",
                input: ["span": span.spec, "latitude": latitude.spec, "points": points.spec],
                output: ["zoomLevel": MapZoom.zoomLevel(span: span, latitude: latitude, points: points).spec],
                tolerance: 1e-9
            )
        }
        zoomLevel("zoom 0 shows the equator 512 points long", span: 40_075_016.686, latitude: 0, points: 512)
        zoomLevel("half the span is one level closer", span: 20_037_508.343, latitude: 0, points: 512)
        zoomLevel("twice the width is one level closer", span: 40_075_016.686, latitude: 0, points: 1_024)
        zoomLevel("at 60 degrees the same span is one level further out", span: 20_037_508.343, latitude: 60,
                  points: 512)
        zoomLevel("a phone's map 350 points wide showing 4 km", span: 4_000, latitude: 38.7, points: 350)
        zoomLevel("south mirrors north", span: 4_000, latitude: -38.7, points: 350)
        zoomLevel("a plane's span far north", span: 128_000, latitude: 64.1, points: 402)
        zoomLevel("at the pole", span: 4_000, latitude: 90, points: 350)
        zoomLevel("beyond the pole is not a number", span: 4_000, latitude: 100, points: 350)
        zoomLevel("no span is infinitely close", span: 0, latitude: 0, points: 350)
        zoomLevel("no width is infinitely far", span: 4_000, latitude: 0, points: 0)
        try spec.finish()
    }
}
