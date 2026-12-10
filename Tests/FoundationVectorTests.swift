import XCTest

/// What the Swift standard library and Foundation give for numbers and dates where Kotlin's own
/// functions give something else, in spec/Foundation.json, which android/logic's Foundation.kt must
/// match. Only cases that Apple's Foundation and the box's give alike: no tie that only ICU's
/// shortest decimal decides, no negative numbers in French, no fraction of a second to read.
final class FoundationVectorTests: XCTestCase {
    func testVectors() throws {
        var spec = Spec("Foundation", about: "What the Swift standard library and Foundation give where Kotlin's own"
            + " functions differ, written by Tests/FoundationVectorTests.swift and checked by it and by"
            + " android/logic's FoundationTest. Not to be edited: WRITE_SPEC=1 ci/local-check.sh writes them again.")

        func values(_ name: String, call: String, _ inputs: [Double], _ transform: (Double) -> SpecValue) {
            spec.add(name, call: call, input: ["values": inputs.spec], output: ["values": .array(inputs.map(transform))])
        }
        values("rounded(): halves go away from zero", call: "rounded", [0.5, 1.5, 2.5, -0.5, -1.5, -2.5]) {
            $0.rounded().spec
        }
        values("rounded(): just under a half goes down, and zero keeps its sign", call: "rounded",
               [0.49999999999999994, -0.49999999999999994, 2.4999999999999996, -0.4, 0.0, -0.0]) { $0.rounded().spec }
        values("rounded(): large, ordinary and special values", call: "rounded",
               [4_503_599_627_370_495.5, 1e300, -12.4, 359.6, .nan, .infinity, -.infinity]) { $0.rounded().spec }
        values("Int(_:) keeps the whole part, towards zero", call: "int",
               [2.9, -2.9, 0.999, -0.999, 359.6, 9_007_199_254_740_992, -9.2e18]) { Int($0).spec }

        func format(_ name: String, _ format: String, _ values: [Double]) {
            spec.add(name, call: "format",
                     input: ["format": format.spec, "arguments": .array(values.map { SpecValue.array([$0.spec]) })],
                     output: ["strings": values.map { String(format: format, $0) }.spec])
        }
        format("String(format: %.0f) rounds the exact value, a tie to even", "%.0f",
               [0.5, 1.5, 2.5, 3.5, 0.49999999999999994, 107.99999999999999, 36, 1e21, -0.4, 0])
        format("String(format: %.1f) rounds the exact value, a tie to even", "%.1f",
               [0.05, 0.15, 0.25, 0.35, 0.45, 2.5, 6.944444444444445, 99.95, -0.04, 0])
        let pace = [(6, 40), (0, 5), (83, 20), (100, 0)]
        spec.add("String(format: %d:%02d) pads with zeros", call: "format",
                 input: ["format": "%d:%02d", "arguments": .array(pace.map { SpecValue.array([$0.0.spec, $0.1.spec]) })],
                 output: ["strings": pace.map { String(format: "%d:%02d", $0.0, $0.1) }.spec])

        func pairs(_ name: String, call: String, _ pairs: [(Double, Double)], _ function: (Double, Double) -> Double) {
            spec.add(name, call: call,
                     input: ["pairs": .array(pairs.map { SpecValue.array([$0.0.spec, $0.1.spec]) })],
                     output: ["values": pairs.map { function($0.0, $0.1) }.spec])
        }
        let special: [(Double, Double)] = [
            (1, 2), (2, 1), (.nan, 1), (1, .nan), (0.0, -0.0), (-0.0, 0.0), (.infinity, -.infinity), (.nan, .nan),
        ]
        pairs("max(x, y) is y >= x ? y : x", call: "max", special) { max($0, $1) }
        pairs("min(x, y) is y < x ? y : x", call: "min", special) { min($0, $1) }
        pairs("truncatingRemainder(dividingBy:) keeps the sign of the dividend", call: "truncatingRemainder",
              [(359.6, 360), (720.5, 360), (-30, 360), (360, 360), (-0.0, 360), (5.5, -2)]) {
            $0.truncatingRemainder(dividingBy: $1)
        }
        let sequences: [[Double]] = [[3, .nan, 5], [.nan, 3, 5], [3, .nan, 1], [0.0, -0.0], [-0.0, 0.0], [], [7]]
        spec.add("max() of a sequence", call: "sequenceMax", input: ["sequences": sequences.spec],
                 output: ["values": sequences.map { $0.max() }.spec])
        spec.add("min() of a sequence", call: "sequenceMin", input: ["sequences": sequences.spec],
                 output: ["values": sequences.map { $0.min() }.spec])

        func integers(_ identifier: String, _ values: [Int], _ which: String = "") {
            let locale = Locale(identifier: identifier)
            spec.add("Int.formatted in \(identifier)\(which)", call: "formattedInteger",
                     input: ["locale": identifier.spec, "values": values.spec],
                     output: ["strings": values.map { normalizedSpaces($0.formatted(.number.locale(locale))) }.spec])
        }
        func numbers(_ identifier: String, fractionLength: Int, _ values: [Double], _ which: String = "") {
            let locale = Locale(identifier: identifier)
            let strings = values.map {
                normalizedSpaces($0.formatted(.number.precision(.fractionLength(fractionLength)).locale(locale)))
            }
            spec.add("Double.formatted with \(fractionLength) fraction digits in \(identifier)\(which)",
                     call: "formattedNumber",
                     input: ["locale": identifier.spec, "fractionLength": fractionLength.spec, "values": values.spec],
                     output: ["strings": strings.spec])
        }
        for identifier in ["en_US", "en_GB", "de_DE", "fr_FR"] {
            integers(identifier, [0, 7, 999, 1_000, 10_970, 35_991, 1_234_567])
            numbers(identifier, fractionLength: 1,
                    [0, 0.04, 0.06, 0.2, 0.25, 0.75, 12.3, 99.94, 99.96, 1_234.567, 123_456.78])
            numbers(identifier, fractionLength: 0, [0, 0.4, 0.6, 2.5, 3.5, 99.4, 99.6, 1_234.5, 1_235.5, 1_234_567])
        }
        for identifier in ["en_US", "de_DE"] {
            integers(identifier, [-12, -1_200, -1_234_567], " below zero")
            // A minus stays on a value that rounds to zero, and on -0.0 itself.
            numbers(identifier, fractionLength: 1, [-0.0, -0.04, -0.4, -0.6, -12.25, -1_234.5], " below zero")
            numbers(identifier, fractionLength: 0, [-0.0, -0.4, -0.6, -12.25, -1_234.5], " below zero")
        }

        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let dates: [Double] = [0, 817_692_800, -978_307_200, 857_131_200, 820_454_399, 817_692_800.7]
        let written = try dates.map {
            try JSONDecoder().decode([String].self, from: encoder.encode([Date(timeIntervalSinceReferenceDate: $0)]))[0]
        }
        spec.add("JSONEncoder's .iso8601 writes whole seconds in UTC", call: "iso8601", input: ["dates": dates.spec],
                 output: ["strings": written.spec])
        let texts = ["2001-01-01T00:00:00Z", "2026-11-30T00:53:20Z", "1970-01-01T00:00:00Z", "2028-02-29T12:00:00Z",
                     "not a date", ""]
        let read = texts.map {
            try? decoder.decode([Date].self, from: JSONEncoder().encode([$0]))[0].timeIntervalSinceReferenceDate
        }
        spec.add("JSONDecoder's .iso8601 reads what it writes", call: "fromIso8601", input: ["strings": texts.spec],
                 output: ["dates": read.spec])

        let since1970: [Double] = [1_796_000_000, 0, 1.5, -1]
        spec.add("Date's constants and its seconds since 1970", call: "date", input: ["since1970": since1970.spec],
                 output: [
                     "distantPast": Date.distantPast.timeIntervalSinceReferenceDate.spec,
                     "distantFuture": Date.distantFuture.timeIntervalSinceReferenceDate.spec,
                     "timeIntervalBetween1970AndReferenceDate": Date.timeIntervalBetween1970AndReferenceDate.spec,
                     "sinceReferenceDate": since1970.map { Date(timeIntervalSince1970: $0).timeIntervalSinceReferenceDate }
                         .spec,
                     "backSince1970": since1970.map { Date(timeIntervalSince1970: $0).timeIntervalSince1970 }.spec,
                 ])
        try spec.finish()
    }
}
