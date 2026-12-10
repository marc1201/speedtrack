import XCTest
@testable import SpeedTrack

/// The golden vectors of StillnessDetector, spec/StillnessDetector.json, which the Kotlin port in
/// android/logic must match: the cases of StillnessDetectorTests and every branch. VectorSupport.swift
/// says how they are written and checked.
final class StillnessDetectorVectorTests: XCTestCase {
    /// One call on a detector, at a time in seconds after the case's start.
    private enum Step {
        case record(x: Double, y: Double, z: Double, after: TimeInterval)
        case isStill(after: TimeInterval)
    }

    func testVectors() throws {
        var spec = Spec("StillnessDetector")
        spec.add("the constants", call: "constants", input: [:], output: [
            "threshold": StillnessDetector.threshold.spec, "holdTime": StillnessDetector.holdTime.spec,
        ])

        /// A detector given `steps` in order. The input holds each step's absolute time, and the
        /// output each step's result: null for a sample, whether the device is still for a question.
        func detector(_ name: String, start: TimeInterval = 1_000, _ steps: [Step]) {
            var detector = StillnessDetector()
            var input: [SpecValue] = []
            var output: [SpecValue] = []
            for step in steps {
                switch step {
                case let .record(x, y, z, after):
                    let time = Date(timeIntervalSinceReferenceDate: start).addingTimeInterval(after)
                    detector.record(x: x, y: y, z: z, at: time)
                    input.append(["record": [x, y, z].spec, "at": time.timeIntervalSinceReferenceDate.spec])
                    output.append(.null)
                case let .isStill(after):
                    let time = Date(timeIntervalSinceReferenceDate: start).addingTimeInterval(after)
                    input.append(["isStill": time.timeIntervalSinceReferenceDate.spec])
                    output.append(detector.isStill(at: time).spec)
                }
            }
            spec.add(name, call: "steps", input: ["steps": .array(input)], output: ["steps": .array(output)])
        }

        detector("nothing recorded is not still", [.isStill(after: 0)])
        detector("still only after the hold time", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0.01, y: 0, z: 0, after: 1),
            .isStill(after: 1.9), .isStill(after: 2),
        ])
        detector("movement restarts the hold time", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0, y: 0.5, z: 0, after: 1),
            .record(x: 0, y: 0, z: 0, after: 1.1), .isStill(after: 2.5), .isStill(after: 3.1),
        ])
        detector("movement counts across all three axes", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0.02, y: 0.02, z: 0.02, after: 1), .isStill(after: 2.5),
        ])
        detector("movement against the axes counts too", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: -0.02, y: -0.02, z: -0.02, after: 1),
            .isStill(after: 2.5),
        ])
        detector("exactly the threshold is movement", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0, y: 0, z: StillnessDetector.threshold, after: 1),
            .isStill(after: 2.5), .record(x: 0, y: 0, z: 0, after: 3), .isStill(after: 5),
        ])
        detector("just under the threshold is quiet", [
            .record(x: 0.0299, y: 0, z: 0, after: 0), .isStill(after: 1.999), .isStill(after: 2),
        ])
        detector("later quiet samples keep the first quiet time", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0.01, y: 0, z: 0, after: 1.5), .isStill(after: 2),
        ])
        detector("a time before the quiet began is not still", [
            .record(x: 0, y: 0, z: 0, after: 5), .isStill(after: 0), .isStill(after: 5),
        ])
        detector("a sample that is not a number counts as quiet", [
            .record(x: .nan, y: 0, z: 0, after: 0), .isStill(after: 2),
        ])
        detector("an infinite sample is movement", [
            .record(x: 0, y: 0, z: 0, after: 0), .record(x: 0, y: .infinity, z: 0, after: 1), .isStill(after: 3),
        ])
        detector("times in 2026 round as in Swift", start: 818_000_000, [
            .record(x: 0, y: 0, z: 0, after: 0.3), .isStill(after: 2.2999), .isStill(after: 2.3),
        ])
        try spec.finish()
    }
}
