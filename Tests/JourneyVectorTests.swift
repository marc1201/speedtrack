import XCTest
@testable import SpeedTrack

/// The golden vectors of Journey.swift, spec/Journey.json, which the Kotlin port in android/logic
/// must match: Journey and JourneyStore with the cases of JourneyTests, every branch and the edges of
/// each, the JSON of a saved journey, and files as Swift's JourneyStore writes them, which the port
/// must read. Summaries use en_US, en_GB, de_DE and fr_FR, with no distance near a tie of its label.
/// Files that only Swift's lenient reader takes stay out: see Journey.decode in android/logic.
/// VectorSupport.swift says how they are written and checked.
final class JourneyVectorTests: XCTestCase {
    private typealias Step = RouteVectors.Step

    /// 2026-11-30T00:53:20Z, JourneyTests' start.
    private let start = 817_692_800.0

    /// What makes a journey in a vector: a route given steps, ended at a time, with an id. The route
    /// is new, or made from a finished path.
    private struct Made {
        var id = "E621E1F8-C36C-495A-93FC-0C247A3E6E5F"
        let steps: [Step]
        var endedAt = 817_693_400.0
        var finished: [[RouteTrack.Point]]?

        var journey: Journey? {
            Journey(
                route: RouteVectors.route(steps, from: finished.map { RouteTrack(finished: $0) } ?? RouteTrack()),
                endedAt: Date(timeIntervalSinceReferenceDate: endedAt), id: UUID(uuidString: id)!
            )
        }

        var input: SpecValue {
            var fields: [(String, SpecValue)] = [
                ("id", id.spec), ("steps", .array(steps.map { RouteVectors.input($0) })), ("endedAt", endedAt.spec),
            ]
            if let finished {
                fields.append(("finished", RouteVectors.value(finished)))
            }
            return .object(fields)
        }
    }

    /// A call on a store, or a look at its folder.
    private enum StoreStep {
        case save(Int)
        case delete(Int)
        case load
        /// The names in the folder, and what each file that holds JSON holds.
        case files
        /// A file written by something else.
        case write(String, String)
        case createDirectory(String)
        /// A file where the store's folder should be.
        case blockFolder
    }

    /// A point `step` thousandths of a degree north of the equator, about 111 m apart, as
    /// JourneyTests makes them.
    private func point(_ step: Int, speed: Double? = nil) -> RouteTrack.Point {
        RouteTrack.Point(
            position: GeoPoint(latitude: Double(step) / 1_000, longitude: 0), speed: speed, altitude: Double(step) * 10
        )
    }

    private func at(_ latitude: Double, _ longitude: Double, speed: Double? = nil, altitude: Double? = nil)
        -> RouteTrack.Point {
        RouteTrack.Point(position: GeoPoint(latitude: latitude, longitude: longitude), speed: speed, altitude: altitude)
    }

    private func fix(_ point: RouteTrack.Point) -> Step {
        .record(point, accuracy: 5)
    }

    /// Two stretches of two points each, with a pause between them, as JourneyTests makes them.
    private var pausedRoute: [Step] {
        [
            .start(at: start), fix(point(0, speed: 10)), fix(point(1, speed: 30)), .pause, .resume,
            fix(point(5, speed: 20)), fix(point(6)),
        ]
    }

    private func described(_ journey: Journey?) -> SpecValue {
        guard let journey else { return .null }
        let area = journey.area
        return [
            "id": journey.id.uuidString.spec, "startedAt": journey.startedAt.timeIntervalSinceReferenceDate.spec,
            "endedAt": journey.endedAt.timeIntervalSinceReferenceDate.spec,
            "segments": RouteVectors.value(journey.segments), "topSpeed": journey.topSpeed.spec,
            "area": [
                "south": area.south.spec, "north": area.north.spec, "west": area.west.spec, "east": area.east.spec,
            ],
            "route": RouteVectors.state(journey.route),
        ]
    }

    /// A new, empty folder, which goes when the test ends.
    private func temporaryDirectory() throws -> URL {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("journey-vectors-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        return directory
    }

    /// The names in a folder, in order, and what each file that holds JSON holds, with its keys in
    /// order: JourneyStore writes them in an order that changes from run to run.
    private func files(in directory: URL) -> SpecValue {
        let names = ((try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []).sorted()
        let json = names.compactMap { name -> (String, SpecValue)? in
            guard let data = FileManager.default.contents(atPath: directory.appendingPathComponent(name).path),
                  let tree = try? JSONDecoder().decode(SpecValue.self, from: data)
            else { return nil }
            return (name, tree)
        }
        return ["names": names.spec, "json": .object(json)]
    }

    func testVectors() throws {
        var spec = Spec("Journey")
        spec.add("the constants", call: "constants", input: [:], output: ["minimumSpan": Journey.minimumSpan.spec])

        func journey(_ name: String, _ made: Made) {
            spec.add(name, call: "journey", input: made.input, output: ["journey": described(made.journey)])
        }
        journey("no journey from a route that is off", Made(steps: []))
        journey("no journey from a route without points", Made(steps: [.start(at: start)]))
        journey("no journey from a single point", Made(steps: [.start(at: start), fix(point(0))]))
        journey("a journey from two points", Made(steps: [
            .start(at: start), fix(point(0, speed: 10)), fix(point(1, speed: 12)),
        ]))
        journey("no journey from single points in several stretches", Made(steps: [
            .start(at: start), fix(point(0)), .pause, .resume, fix(point(5)),
        ]))
        journey("no journey once tracking stopped", Made(steps: pausedRoute + [.stop]))
        journey("no journey from a finished path, which has no start",
                Made(steps: [], finished: [[point(0, speed: 10), point(1, speed: 30)]]))
        journey("a finished path that starts again makes a journey of what follows", Made(
            steps: [.start(at: start), fix(point(7, speed: 3)), fix(point(8))],
            finished: [[point(0, speed: 10), point(1, speed: 30)]]
        ))
        journey("a paused route makes a journey", Made(steps: pausedRoute + [.pause]))
        journey("a journey keeps the stretches and when tracking ran, but no empty stretch",
                Made(steps: pausedRoute + [.pause, .resume]))
        journey("the top speed of a path without speeds is none", Made(steps: [
            .start(at: start), fix(point(0)), fix(point(1)),
        ]))
        journey("a top speed that is not a number counts only when it comes first", Made(steps: [
            .start(at: start), fix(point(0, speed: .nan)), fix(point(1, speed: 5)),
        ]))
        journey("a later speed that is not a number is passed over", Made(steps: [
            .start(at: start), fix(point(0, speed: 5)), fix(point(1, speed: .nan)), fix(point(2, speed: 3)),
        ]))
        journey("minus zero before zero is the top speed", Made(steps: [
            .start(at: start), fix(point(0, speed: -0.0)), fix(point(1, speed: 0)),
        ]))
        journey("zero before minus zero is the top speed", Made(steps: [
            .start(at: start), fix(point(0, speed: 0)), fix(point(1, speed: -0.0)),
        ]))
        journey("a negative top speed", Made(steps: [
            .start(at: start), fix(point(0, speed: -5)), fix(point(1, speed: -3)),
        ]))
        journey("the area of a path due north is widened east to west", Made(steps: [
            .start(at: start), fix(point(0)), fix(point(20)),
        ]))
        journey("the area of a short path is widened around its middle", Made(steps: pausedRoute))
        journey("a path as wide as the least span is not widened", Made(steps: [
            .start(at: start), fix(at(0, 0)), fix(at(0.01, 0.01)),
        ]))
        journey("a long path is not widened", Made(steps: [
            .start(at: start), fix(at(38.7223, -9.1393, speed: 70, altitude: 50)),
            fix(at(41.1579, -8.6291, speed: 65, altitude: 80)),
        ]))
        journey("the area of a path across the 180° meridian spans the world", Made(steps: [
            .start(at: start), fix(at(0, 179.9995)), fix(at(0, -179.9995)),
        ]))
        journey("a first point that is not a number leaves the area without latitudes", Made(steps: [
            .start(at: start), fix(at(.nan, 0)), fix(at(0.001, 0)),
        ]))
        journey("a later point that is not a number is passed over by the area", Made(steps: [
            .start(at: start), fix(at(0.001, 0)), fix(at(.nan, 0)),
        ]))
        journey("an id in small letters is the same id", Made(id: "a8098c1a-f86e-11da-bd1a-00112444be1e",
                                                              steps: pausedRoute))
        journey("the end may come before the start", Made(steps: pausedRoute, endedAt: start - 60))
        journey("times keep their fractions until the journey is saved", Made(
            id: "00000000-0000-0000-0000-000000000000",
            steps: [.start(at: 818_000_000.123), fix(point(0)), fix(point(1))], endedAt: 818_000_600.456
        ))

        /// Metres along journeys, which go through sin, cos and asin and so may differ in their last
        /// bits.
        func distances(_ name: String, _ made: [Made]) {
            spec.add(name, call: "distance", input: ["journeys": .array(made.map(\.input))],
                     output: ["distances": made.map { $0.journey!.distance }.spec], tolerance: 1e-9)
        }
        distances("the distance leaves out the pauses", [Made(steps: pausedRoute)])
        distances("distances along paths", [
            Made(steps: [.start(at: start), .recordSteps(0...99)]),
            Made(steps: [.start(at: start), fix(at(38.7223, -9.1393)), fix(at(41.1579, -8.6291))]),
            Made(steps: [.start(at: start), fix(at(0, 179.9995)), fix(at(0, -179.9995))]),
            // Half the world to a point that is not a number, and half the world back.
            Made(steps: [.start(at: start), fix(point(0)), fix(at(.nan, 0)), fix(point(2))]),
        ])

        let summarized = [
            Made(steps: pausedRoute),
            Made(steps: [.start(at: start), fix(point(0)), fix(point(1))]),
            Made(steps: [.start(at: start), fix(point(0, speed: .nan)), fix(point(1, speed: 5))]),
            Made(steps: [.start(at: start), fix(point(0, speed: -0.0)), fix(point(1, speed: 0))]),
            Made(steps: [.start(at: start), fix(point(0, speed: -5)), fix(point(1, speed: -3))]),
            Made(steps: [.start(at: start), .recordSteps(0...99)]),
            Made(steps: [
                .start(at: start), fix(at(38.7223, -9.1393, speed: 70)), fix(at(41.1579, -8.6291, speed: 65)),
            ]),
            Made(steps: [.start(at: start), fix(at(.nan, 0)), fix(at(0.001, 0, speed: 250))]),
        ]
        for identifier in ["en_US", "en_GB", "de_DE", "fr_FR"] {
            let locale = Locale(identifier: identifier)
            let summaries = summarized.map { made -> SpecValue in
                let journey = made.journey!
                return .object(SpeedUnit.allCases.map { unit in
                    (unit.rawValue, normalizedSpaces(journey.summary(in: unit, locale: locale)).spec)
                })
            }
            spec.add("summaries in \(identifier)", call: "summary",
                     input: ["locale": identifier.spec, "journeys": .array(summarized.map(\.input))],
                     output: ["summaries": .array(summaries)])
        }

        func equality(_ name: String, _ made: [Made], _ pairs: [(Int, Int)]) {
            let journeys = made.map { $0.journey! }
            spec.add(
                name, call: "equality",
                input: [
                    "journeys": .array(made.map(\.input)),
                    "pairs": .array(pairs.map { pair -> SpecValue in [pair.0.spec, pair.1.spec] }),
                ],
                output: ["equal": pairs.map { journeys[$0.0] == journeys[$0.1] }.spec]
            )
        }
        let other = "6F9619FF-8B86-4011-B42D-00C04FC964FF"
        equality("journeys are equal when their ids, times and points are", [
            Made(steps: pausedRoute), Made(steps: pausedRoute), Made(id: other, steps: pausedRoute),
            Made(steps: pausedRoute, endedAt: start),
            Made(steps: Array(pausedRoute.dropLast()) + [fix(point(6, speed: 1))]),
            Made(steps: [Step.start(at: start + 1)] + pausedRoute.dropFirst()),
            Made(steps: [.start(at: start), fix(point(0, speed: .nan)), fix(point(1))]),
            Made(steps: [.start(at: start), fix(point(0, speed: .nan)), fix(point(1))]),
            Made(steps: [.start(at: start), fix(point(0, speed: -0.0)), fix(point(1))]),
            Made(steps: [.start(at: start), fix(point(0, speed: 0)), fix(point(1))]),
            Made(id: "e621e1f8-c36c-495a-93fc-0c247a3e6e5f", steps: pausedRoute),
        ], [(0, 1), (0, 2), (0, 3), (0, 4), (0, 5), (6, 7), (8, 9), (0, 10)])

        /// A store in a folder that does not exist yet, given `steps` in order.
        func store(_ name: String, directory components: [String] = ["Journeys"], _ made: [Made],
                   _ steps: [StoreStep]) throws {
            let directory = try components.reduce(temporaryDirectory()) { $0.appendingPathComponent($1) }
            let store = JourneyStore(directory: directory)
            let journeys = made.map { $0.journey! }
            var input: [SpecValue] = []
            var output: [SpecValue] = []
            for step in steps {
                switch step {
                case let .save(index):
                    input.append(["save": index.spec])
                    output.append((try? store.save(journeys[index])) == nil ? "threw" : .null)
                case let .delete(index):
                    input.append(["delete": index.spec])
                    output.append((try? store.delete(journeys[index])) == nil ? "threw" : .null)
                case .load:
                    input.append(["load": true])
                    output.append(.array(store.load().map { described($0) }))
                case .files:
                    input.append(["files": true])
                    output.append(files(in: directory))
                case let .write(fileName, text):
                    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                    try Data(text.utf8).write(to: directory.appendingPathComponent(fileName))
                    input.append(["write": ["name": fileName.spec, "text": text.spec]])
                    output.append(.null)
                case let .createDirectory(folder):
                    try FileManager.default.createDirectory(
                        at: directory.appendingPathComponent(folder), withIntermediateDirectories: true
                    )
                    input.append(["createDirectory": folder.spec])
                    output.append(.null)
                case .blockFolder:
                    try FileManager.default.createDirectory(
                        at: directory.deletingLastPathComponent(), withIntermediateDirectories: true
                    )
                    try Data("not a folder".utf8).write(to: directory)
                    input.append(["blockFolder": true])
                    output.append(.null)
                }
            }
            spec.add(name, call: "store", input: [
                "directory": components.spec, "journeys": .array(made.map(\.input)), "steps": .array(input),
            ], output: ["steps": .array(output)])
        }
        let older = Made(id: "E621E1F8-C36C-495A-93FC-0C247A3E6E5F", steps: pausedRoute, endedAt: start + 60)
        let newer = Made(id: other, steps: [.start(at: start + 3_600), fix(point(0, speed: 5)), fix(point(1))],
                         endedAt: start + 4_000)
        try store("the store keeps journeys newest first and deletes them", [older, newer], [
            .load, .save(0), .save(1), .load, .files, .delete(0), .load, .delete(0), .files,
        ])
        try store("the store passes over a file it cannot read and leaves it", [older], [
            .save(0), .write("0B8C6D3A-5F1E-4C2B-9A7D-3E4F5A6B7C8D.json", "not a journey"), .load, .files,
        ])
        try store("a save replaces the file of the same journey", [
            older, Made(id: older.id, steps: [.start(at: start + 7_200), fix(point(30, speed: 8)), fix(point(31))]),
        ], [.save(0), .save(1), .files, .load])
        try store("a saved journey keeps whole seconds of its times", [
            Made(steps: [.start(at: 817_692_800.7), fix(point(0)), fix(point(1))], endedAt: 817_693_400.25),
        ], [.save(0), .files, .load])
        try store("a number that JSON cannot hold is not saved, and the old file stays", [
            older, Made(id: older.id, steps: [.start(at: start), fix(point(0, speed: .nan)), fix(point(1))]),
            Made(id: other, steps: [.start(at: start), fix(point(0)), fix(at(0.001, 0, altitude: .infinity))]),
            Made(id: "F47AC10B-58CC-4372-A567-0E02B2C3D479",
                 steps: [.start(at: start), fix(at(.nan, 0)), fix(point(1))]),
        ], [.save(0), .save(1), .save(2), .save(3), .files, .load])
        try store("the store makes its folder and those above it", directory: ["deep", "er", "Journeys"], [older], [
            .save(0), .files, .load,
        ])
        try store("removing from a folder that does not exist counts as removed", [older], [.delete(0), .load, .files])
        try store("a file where the folder should be makes a save throw and a load find nothing", [older], [
            .blockFolder, .save(0), .load, .delete(0), .files,
        ])
        try store("other files and folders are left alone", [older, newer], [
            .save(0), .write("notes.txt", "not a journey"), .createDirectory("folder.json"), .save(1), .delete(1),
            .files, .load,
        ])
        try store("the JSON of a journey", [
            Made(id: "F47AC10B-58CC-4372-A567-0E02B2C3D479", steps: [
                .start(at: start), fix(at(38.7223, -9.1393, speed: 27.5, altitude: 120)), fix(at(38.73, -9.14)),
                fix(at(38.74, -9.15, speed: 0)), fix(at(38.75, -9.16, altitude: -12.5)), .pause, .resume,
                fix(at(1e-05, -0.0, speed: -0.0, altitude: 1e21)),
                fix(at(0.001, .leastNonzeroMagnitude, speed: 0.1, altitude: 123_456_789.123)),
                .pause, .resume, fix(at(-33.9, 179.9995, speed: 1e-05)), fix(at(-34, -179.9995, altitude: -0.0)),
            ], endedAt: 817_696_000),
        ], [.save(0), .files, .load])

        /// A store's folder holding `files`, and what the store reads from it.
        func decode(_ name: String, _ files: [(String, String)]) throws {
            let directory = try temporaryDirectory().appendingPathComponent("Journeys")
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            for (fileName, text) in files {
                try Data(text.utf8).write(to: directory.appendingPathComponent(fileName))
            }
            spec.add(name, call: "decode",
                     input: ["files": .array(files.map { file -> SpecValue in
                         ["name": file.0.spec, "text": file.1.spec]
                     })],
                     output: ["journeys": .array(JourneyStore(directory: directory).load().map { described($0) })])
        }

        // The file JourneyStore writes for `written`, as JSONEncoder wrote it on the box with its keys
        // in order: the store writes them in an order that changes from run to run, and a fixed text
        // keeps the vector the same where another JSONEncoder spells a number otherwise. The test
        // checks that the store still writes these values.
        let written = try XCTUnwrap(Made(id: "F47AC10B-58CC-4372-A567-0E02B2C3D479", steps: [
            .start(at: 817_692_800.7), fix(at(38, -9, speed: 10, altitude: 120)),
            fix(at(38.7223, -9.1393, speed: 27.5)),
            fix(at(38.73, -9.14)), .pause, .resume, fix(at(1e-05, 1e21, altitude: .leastNonzeroMagnitude)), .pause,
            .resume, fix(at(-33.9, 179.9995, speed: 123_456_789.123, altitude: -430.5)),
            fix(at(-34, -179.9995, speed: 0.1, altitude: 0.001)),
        ], endedAt: 817_696_000).journey)
        let text: String = #"{"endedAt":"2026-11-30T01:46:40Z","id":"F47AC10B-58CC-4372-A567-0E02B2C3D479","#
            + #""segments":[[{"altitude":120,"position":{"latitude":38,"longitude":-9},"speed":10},"#
            + #"{"position":{"latitude":38.7223,"longitude":-9.1393},"speed":27.5},"#
            + #"{"position":{"latitude":38.73,"longitude":-9.14}}],"#
            + #"[{"altitude":5e-324,"position":{"latitude":1e-05,"longitude":1e+21}}],"#
            + #"[{"altitude":-430.5,"position":{"latitude":-33.9,"longitude":179.9995},"speed":123456789.123},"#
            + #"{"altitude":0.001,"position":{"latitude":-34,"longitude":-179.9995},"speed":0.1}]],"#
            + #""startedAt":"2026-11-30T00:53:20Z"}"#
        let saved = try temporaryDirectory()
        try JourneyStore(directory: saved).save(written)
        let savedFile = saved.appendingPathComponent("\(written.id.uuidString).json")
        XCTAssertEqual(
            try JSONDecoder().decode(SpecValue.self, from: Data(contentsOf: savedFile)).inline,
            try JSONDecoder().decode(SpecValue.self, from: Data(text.utf8)).inline,
            "JourneyStore no longer writes the file of the vector"
        )
        try decode("a file as Swift's JourneyStore writes it, with its keys in order", [
            ("\(written.id.uuidString).json", text),
        ])

        /// A journey's file, each part given as JSON.
        func file(id: String = #""E621E1F8-C36C-495A-93FC-0C247A3E6E5F""#,
                  startedAt: String = #""2026-11-30T00:53:20Z""#, endedAt: String = #""2026-11-30T01:03:20Z""#,
                  segments: String = "[]", more: String = "") -> String {
            #"{"id":\#(id),"startedAt":\#(startedAt),"endedAt":\#(endedAt),\#(more)"segments":\#(segments)}"#
        }
        try decode("numbers without a fraction are doubles", [("1.json", file(segments: "[["
            + #"{"position":{"latitude":38,"longitude":-9},"speed":10,"altitude":-5},"#
            + #"{"position":{"latitude":38.001,"longitude":-9}}"# + "]]"))])
        try decode("a speed or altitude that is null or missing is none", [("1.json", file(segments: "[["
            + #"{"position":{"latitude":1,"longitude":2},"speed":null,"altitude":null},"#
            + #"{"position":{"latitude":1.5,"longitude":2}},{"position":{"latitude":1.6,"longitude":2},"altitude":3}"#
            + "]]"))])
        try decode("numbers with exponents", [("1.json", file(
            segments: #"[[{"position":{"latitude":1E-2,"longitude":-2.5e+1},"speed":1e2,"altitude":-1.5E3}]]"#
        ))])
        try decode("keys it does not know are passed over", [("1.json", file(
            segments: #"[[{"position":{"latitude":1,"longitude":2,"elevation":3},"heading":90,"speed":4}]]"#,
            more: #""name":"trip","version":2,"notes":[{"text":"x"}],"#
        ))])
        try decode("a journey without stretches is read as it is", [("1.json", file())])
        try decode("empty stretches and single points are read as they are", [("1.json", file(
            segments: #"[[],[{"position":{"latitude":1,"longitude":2}}],[]]"#
        ))])
        try decode("an id in small letters is read", [("1.json", file(id: #""e621e1f8-c36c-495a-93fc-0c247a3e6e5f""#))])
        try decode("journeys come newest first, whatever their files are called", [
            ("a.json", file(id: #""E621E1F8-C36C-495A-93FC-0C247A3E6E5F""#, startedAt: #""2026-11-30T00:53:20Z""#)),
            ("b.json", file(id: #""6F9619FF-8B86-4011-B42D-00C04FC964FF""#, startedAt: #""2026-12-01T08:00:00Z""#)),
            ("c.json", file(id: #""F47AC10B-58CC-4372-A567-0E02B2C3D479""#, startedAt: #""2026-11-29T23:59:59Z""#)),
        ])
        try decode("only names that end in .json are read", [
            ("notes.txt", file(startedAt: #""2026-11-01T00:00:00Z""#)),
            ("6F9619FF-8B86-4011-B42D-00C04FC964FF.JSON", file(startedAt: #""2026-11-02T00:00:00Z""#)),
            ("F47AC10B-58CC-4372-A567-0E02B2C3D479.json.tmp", file(startedAt: #""2026-11-03T00:00:00Z""#)),
            ("README", file(startedAt: #""2026-11-04T00:00:00Z""#)),
            ("journey.v1.json", file(startedAt: #""2026-11-05T00:00:00Z""#)),
        ])
        try decode("text that is not JSON, or JSON that is not an object, is passed over", [
            ("1.json", "not a journey"), ("2.json", ""), ("3.json", "[]"), ("4.json", "null"), ("5.json", #"{"id":"#),
            ("6.json", "[" + file() + "]"), ("7.json", file(startedAt: #""2026-12-24T18:00:00Z""#)),
        ])
        let position = #"{"latitude":1,"longitude":2}"#
        try decode("a missing or null value is passed over", [
            ("1.json", #"{"startedAt":"2026-11-30T00:53:20Z","endedAt":"2026-11-30T01:03:20Z","segments":[]}"#),
            ("2.json", file(id: "null")),
            ("3.json",
             #"{"id":"E621E1F8-C36C-495A-93FC-0C247A3E6E5F","endedAt":"2026-11-30T01:03:20Z","segments":[]}"#),
            ("4.json", file(endedAt: "null")),
            ("5.json",
             #"{"id":"E621E1F8-C36C-495A-93FC-0C247A3E6E5F","startedAt":"2026-11-30T00:53:20Z","#
                + #""endedAt":"2026-11-30T01:03:20Z"}"#),
            ("6.json", file(segments: "null")),
            ("7.json", file(segments: #"[[{"speed":1}]]"#)),
            ("8.json", file(segments: #"[[{"position":null}]]"#)),
            ("9.json", file(segments: #"[[{"position":{"longitude":2}}]]"#)),
            ("10.json", file(segments: #"[[{"position":{"latitude":null,"longitude":2}}]]"#)),
            ("11.json", file(segments: "[null]")),
            ("12.json", file(segments: "[[null]]")),
        ])
        try decode("a value of the wrong kind is passed over", [
            ("1.json", file(id: "42")), ("2.json", file(startedAt: "817692800")), ("3.json", file(endedAt: "true")),
            ("4.json", file(segments: "{}")), ("5.json", file(segments: "[{\"position\":\(position)}]")),
            ("6.json", file(segments: #"[["x"]]"#)),
            ("7.json", file(segments: #"[[{"position":{"latitude":"1","longitude":2}}]]"#)),
            ("8.json", file(segments: "[[{\"position\":\(position),\"speed\":\"fast\"}]]")),
            ("9.json", file(segments: "[[{\"position\":\(position),\"speed\":true}]]")),
            ("10.json", file(segments: "[[{\"position\":\(position),\"altitude\":[1]}]]")),
            ("11.json", file(segments: #"[[{"position":[1,2]}]]"#)),
        ])
        try decode("an id that is not a UUID is passed over", [
            ("1.json", file(id: #""1-1-1-1-1""#)), ("2.json", file(id: #""{E621E1F8-C36C-495A-93FC-0C247A3E6E5F}""#)),
            ("3.json", file(id: #""E621E1F8C36C495A93FC0C247A3E6E5F""#)), ("4.json", file(id: "\"\"")),
            ("5.json", file(id: #""E621E1F8-C36C-495A-93FC-0C247A3E6E5G""#)),
            ("6.json", file(id: #"" E621E1F8-C36C-495A-93FC-0C247A3E6E5F""#)),
            ("7.json", file(id: #""E621E1F8-C36C-495A-93FC-0C247A3E6E5F0""#)),
            ("8.json", file(id: #""E621E1F8-C36C-495A-93FC0C247A3E6E5F-""#)),
        ])
        try decode("a time that is not in ISO 8601 is passed over", [
            ("1.json", file(startedAt: #""2026-11-30""#)), ("2.json", file(endedAt: #""yesterday""#)),
            ("3.json", file(startedAt: "\"\"")),
        ])
        try decode("a number beyond a double is passed over", [
            ("1.json", file(segments: #"[[{"position":{"latitude":1e400,"longitude":2}}]]"#)),
        ])
        try spec.finish()
    }
}
