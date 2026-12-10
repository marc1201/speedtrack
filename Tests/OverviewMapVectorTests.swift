import XCTest
@testable import SpeedTrack

/// The golden vectors of OverviewMap.swift, spec/OverviewMap.json, which the Kotlin port in
/// android/logic must match: GeoPoint and GeoBox at their edges (the date line, the poles, NaN and
/// -0.0), the file format with each way a file can be damaged, the cases of OverviewMapTests, and the
/// map in the app, App/OverviewMap.dat, which both sides read in place. VectorSupport.swift says how
/// they are written and checked.
///
/// No vector can show where Swift stops the app: a box whose longitudes form no range (a NaN, or a
/// box across the date line from a west past 180 or to an east before -180), asked about a point or
/// a box that its latitudes do not rule out, and a negative limit for places. The Kotlin test checks
/// that the port throws there.
final class OverviewMapVectorTests: XCTestCase {
    /// A point in the file's units, 1/10,000 degree.
    private typealias Point = (latitude: Int32, longitude: Int32)

    /// A map and the input field that names it: the bytes of a file, or the path of the map in the app.
    private struct Source {
        let map: OverviewMap
        let field: (String, SpecValue)
    }

    /// The most ids or names a result lists; a longer one gives its count and a digest instead.
    private static let listed = 24

    /// Writes the file format of tools/build-overview-map.py, as OverviewMapTests does, but with each
    /// name as bytes, so that a name can also be what no String is.
    private func file(
        lines: [(kind: UInt8, points: [Point])] = [],
        places: [(rank: UInt8, point: Point, name: [UInt8])] = [],
        countries: [(first: UInt8, last: UInt8, point: Point, name: [UInt8])] = [],
        magic: String = "SPOM",
        version: UInt8 = 2
    ) -> [UInt8] {
        var bytes = Array(magic.utf8) + [version]
        func add<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { bytes += $0 }
        }
        add(UInt32(lines.count))
        for line in lines {
            add(line.kind)
            add(UInt16(line.points.count))
            if let first = line.points.first {
                add(first.latitude)
                add(first.longitude)
            }
            for (previous, point) in zip(line.points, line.points.dropFirst()) {
                add(Int16(point.latitude - previous.latitude))
                add(Int16(point.longitude - previous.longitude))
            }
        }
        add(UInt32(places.count))
        for place in places {
            add(place.rank)
            add(place.point.latitude)
            add(place.point.longitude)
            add(UInt8(place.name.count))
            bytes += place.name
        }
        add(UInt32(countries.count))
        for country in countries {
            add(country.first)
            add(country.last)
            add(country.point.latitude)
            add(country.point.longitude)
            add(UInt8(country.name.count))
            bytes += country.name
        }
        return bytes
    }

    private func utf8(_ text: String) -> [UInt8] {
        Array(text.utf8)
    }

    /// A UInt32 as the file holds it.
    private func littleEndian(_ value: UInt32) -> [UInt8] {
        withUnsafeBytes(of: value.littleEndian) { Array($0) }
    }

    private func hex(_ bytes: [UInt8]) -> String {
        let digits = Array("0123456789abcdef")
        return String(bytes.flatMap { [digits[Int($0 >> 4)], digits[Int($0 & 15)]] })
    }

    private func source(_ bytes: [UInt8]) throws -> Source {
        Source(map: try OverviewMap(data: Data(bytes)), field: ("file", hex(bytes).spec))
    }

    /// A box of `span` degrees around a point, as OverviewMapTests makes its views.
    private func view(_ latitude: Double, _ longitude: Double, span: Double) -> GeoBox {
        .around(GeoPoint(latitude: latitude, longitude: longitude), latitudeSpan: span, longitudeSpan: span)
    }

    private func pointValue(_ point: GeoPoint) -> SpecValue {
        [point.latitude.spec, point.longitude.spec]
    }

    private func boxValue(_ box: GeoBox) -> SpecValue {
        ["south": box.south.spec, "north": box.north.spec, "west": box.west.spec, "east": box.east.spec]
    }

    private func kindName(_ kind: OverviewMap.Kind) -> SpecValue {
        "\(kind)".spec
    }

    private func zoomsValue(_ zooms: ClosedRange<Double>) -> SpecValue {
        [zooms.lowerBound.spec, zooms.upperBound.spec]
    }

    /// All a map holds.
    private func mapValue(_ map: OverviewMap) -> SpecValue {
        let lines = map.lines.map { line -> SpecValue in
            [
                "id": line.id.spec, "kind": kindName(line.kind), "points": .array(line.points.map(pointValue)),
                "bounds": boxValue(line.bounds),
            ]
        }
        let places = map.places.map { place -> SpecValue in
            ["id": place.id.spec, "name": place.name.spec, "rank": place.rank.spec, "point": pointValue(place.point)]
        }
        let countryNames = map.countryNames.map { country -> SpecValue in
            [
                "id": country.id.spec, "name": country.name.spec, "point": pointValue(country.point),
                "zooms": zoomsValue(country.zooms),
            ]
        }
        return ["lines": .array(lines), "places": .array(places), "countryNames": .array(countryNames)]
    }

    private func lineSample(_ line: OverviewMap.Line) -> SpecValue {
        [
            "id": line.id.spec, "kind": kindName(line.kind), "points": line.points.count.spec,
            "first": pointValue(line.points[0]), "last": pointValue(line.points[line.points.count - 1]),
            "bounds": boxValue(line.bounds),
        ]
    }

    private func placeSample(_ place: OverviewMap.Place) -> SpecValue {
        ["id": place.id.spec, "name": place.name.spec, "rank": place.rank.spec, "point": pointValue(place.point)]
    }

    private func countryNameSample(_ country: OverviewMap.CountryName) -> SpecValue {
        [
            "id": country.id.spec, "name": country.name.spec, "point": pointValue(country.point),
            "zooms": zoomsValue(country.zooms),
        ]
    }

    /// The lines of a view by their ids, or when there are many, their count and kinds, a digest of
    /// their ids, and the first and the last.
    private func linesValue(_ lines: [OverviewMap.Line]) -> SpecValue {
        guard lines.count > Self.listed else { return ["ids": lines.map(\.id).spec] }
        var digest = Digest()
        for line in lines {
            digest.add(int: line.id)
        }
        return [
            "count": lines.count.spec,
            "kinds": OverviewMap.Kind.allCases.map { kind in lines.filter { $0.kind == kind }.count }.spec,
            "idDigest": digest.spec, "first": lineSample(lines[0]), "last": lineSample(lines[lines.count - 1]),
        ]
    }

    private func placesValue(_ places: [OverviewMap.Place]) -> SpecValue {
        guard places.count > Self.listed else {
            return ["ids": places.map(\.id).spec, "names": places.map(\.name).spec]
        }
        var digest = Digest()
        for place in places {
            digest.add(int: place.id)
        }
        return [
            "count": places.count.spec, "idDigest": digest.spec, "first": placeSample(places[0]),
            "last": placeSample(places[places.count - 1]),
        ]
    }

    private func countryNamesValue(_ countries: [OverviewMap.CountryName]) -> SpecValue {
        guard countries.count > Self.listed else { return ["names": countries.map(\.name).spec] }
        var digest = Digest()
        for country in countries {
            digest.add(int: country.id)
        }
        return [
            "count": countries.count.spec, "idDigest": digest.spec, "first": countryNameSample(countries[0]),
            "last": countryNameSample(countries[countries.count - 1]),
        ]
    }

    func testVectors() throws {
        var spec = Spec("OverviewMap")
        spec.add("the constants", call: "constants", input: [:], output: [
            "detailLimit": OverviewMap.detailLimit.spec, "smallestShare": OverviewMap.smallestShare.spec,
            "lineLimit": OverviewMap.lineLimit.spec, "placeLimit": OverviewMap.placeLimit.spec,
            "margin": OverviewMap.margin.spec, "countryNameShift": OverviewMap.countryNameShift.spec,
            "countryNameMaxZoom": OverviewMap.countryNameMaxZoom.spec, "empty": mapValue(.empty),
        ])
        spec.add("the kinds in the order of their importance", call: "kinds", input: [:], output: [
            "kinds": .array(OverviewMap.Kind.allCases.map { kind -> SpecValue in
                ["name": kindName(kind), "rawValue": Int(kind.rawValue).spec, "isDetail": kind.isDetail.spec]
            }),
        ])
        let rawValues: [UInt8] = [0, 1, 2, 3, 4, 5, 6, 9, 255]
        spec.add("a kind from its raw value, a byte of the file", call: "kindOf",
                 input: ["rawValues": rawValues.map { Int($0) }.spec],
                 output: ["kinds": .array(rawValues.map { raw -> SpecValue in
                     OverviewMap.Kind(rawValue: raw).map(kindName) ?? .null
                 })])

        func around(_ name: String, _ latitude: Double, _ longitude: Double, latitudeSpan: Double, longitudeSpan: Double) {
            let center = GeoPoint(latitude: latitude, longitude: longitude)
            let box = GeoBox.around(center, latitudeSpan: latitudeSpan, longitudeSpan: longitudeSpan)
            spec.add(name, call: "around", input: [
                "center": pointValue(center), "latitudeSpan": latitudeSpan.spec, "longitudeSpan": longitudeSpan.spec,
            ], output: [
                "box": boxValue(box), "latitudeSpan": box.latitudeSpan.spec, "longitudeSpan": box.longitudeSpan.spec,
            ])
        }
        around("a box around Lisbon", 38.72, -9.14, latitudeSpan: 0.6, longitudeSpan: 0.6)
        around("a box across the date line from its west", 0, 179.5, latitudeSpan: 2, longitudeSpan: 2)
        around("a box across the date line from its east", 0, -179.5, latitudeSpan: 2, longitudeSpan: 2)
        around("a box that ends at 180 ends at -180", 0, 179.5, latitudeSpan: 1, longitudeSpan: 1)
        around("a box that starts at -180", 0, -179.5, latitudeSpan: 1, longitudeSpan: 1)
        around("a box stops at the north pole", 89.5, 0, latitudeSpan: 2, longitudeSpan: 2)
        around("a box stops at the south pole", -89.5, 0, latitudeSpan: 2, longitudeSpan: 2)
        around("a box taller than the world stops at both poles", 0, 0, latitudeSpan: 400, longitudeSpan: 10)
        around("a center beyond the pole turns the box upside down", 95, 0, latitudeSpan: 2, longitudeSpan: 2)
        around("a box as wide as the world covers every longitude", 0, 10, latitudeSpan: 10, longitudeSpan: 360)
        around("a box wider than the world covers every longitude", 0, 10, latitudeSpan: 10, longitudeSpan: 400)
        around("a box just narrower than the world", 0, 10, latitudeSpan: 10, longitudeSpan: 359.99999999999994)
        around("no span is a single point", 0, 10, latitudeSpan: 0, longitudeSpan: 0)
        around("a longitude span that is not a number covers the world", 0, 10, latitudeSpan: 10, longitudeSpan: .nan)
        around("an infinite longitude span covers the world", 0, 10, latitudeSpan: 10, longitudeSpan: .infinity)
        around("a latitude span that is not a number gives no latitudes", 0, 10, latitudeSpan: .nan, longitudeSpan: 10)
        around("an infinite latitude span stops at the poles", 0, 10, latitudeSpan: .infinity, longitudeSpan: 10)
        around("a negative span turns the box inside out", 10, 10, latitudeSpan: -2, longitudeSpan: -2)
        around("a center past 180 comes back into the world", 0, 540, latitudeSpan: 2, longitudeSpan: 2)
        around("a center far west comes back into the world", 0, -900, latitudeSpan: 2, longitudeSpan: 2)
        around("360 degrees west of -180 is -180, through a remainder of -0.0", 0, -540, latitudeSpan: 1, longitudeSpan: 0)
        around("a center at -0.0 keeps the sign where Swift does", -0.0, -0.0, latitudeSpan: 0, longitudeSpan: 0)
        around("a center whose longitude is not a number gives no longitudes", 0, .nan, latitudeSpan: 2, longitudeSpan: 2)
        around("a center whose latitude is not a number gives no latitudes", .nan, 0, latitudeSpan: 2, longitudeSpan: 2)

        func enclosing(_ name: String, _ points: [GeoPoint]) {
            spec.add(name, call: "enclosing", input: ["points": .array(points.map(pointValue))],
                     output: ["box": boxValue(.enclosing(points))])
        }
        enclosing("no points are enclosed by a box of zeros", [])
        enclosing("one point is enclosed by a box of no size", [GeoPoint(latitude: 38.7, longitude: -9.1)])
        enclosing("the box around a line", [
            GeoPoint(latitude: 38.7, longitude: -9.1), GeoPoint(latitude: 38.71, longitude: -9.125),
            GeoPoint(latitude: 38.69, longitude: -9.1),
        ])
        enclosing("a NaN first stays, and a NaN after it is passed over", [
            GeoPoint(latitude: .nan, longitude: 1), GeoPoint(latitude: 2, longitude: .nan),
            GeoPoint(latitude: 1, longitude: 3),
        ])
        enclosing("of two zeros the first stays", [
            GeoPoint(latitude: 0.0, longitude: -0.0), GeoPoint(latitude: -0.0, longitude: 0.0),
        ])
        enclosing("infinities", [GeoPoint(latitude: -.infinity, longitude: 1), GeoPoint(latitude: 1, longitude: .infinity)])

        func query(_ name: String, _ box: GeoBox, points: [GeoPoint], boxes: [GeoBox]) {
            spec.add(name, call: "box", input: [
                "box": boxValue(box), "points": .array(points.map(pointValue)), "boxes": .array(boxes.map(boxValue)),
            ], output: [
                "latitudeSpan": box.latitudeSpan.spec, "longitudeSpan": box.longitudeSpan.spec,
                "contains": points.map { box.contains($0) }.spec, "intersects": boxes.map { box.intersects($0) }.spec,
            ])
        }
        let world = GeoBox(south: -90, north: 90, west: -180, east: 180)
        query("an ordinary box holds its edges", GeoBox(south: 38, north: 39, west: -10, east: -9), points: [
            GeoPoint(latitude: 38.5, longitude: -9.5), GeoPoint(latitude: 38, longitude: -10),
            GeoPoint(latitude: 39, longitude: -9), GeoPoint(latitude: 38, longitude: -9.5),
            GeoPoint(latitude: 39.00000000000001, longitude: -9.5), GeoPoint(latitude: 37.99999999999999, longitude: -9.5),
            GeoPoint(latitude: 38.5, longitude: -10.000000000000002), GeoPoint(latitude: 38.5, longitude: -8.999999999999998),
            GeoPoint(latitude: .nan, longitude: -9.5), GeoPoint(latitude: 38.5, longitude: .nan),
            GeoPoint(latitude: 38.5, longitude: 170.5),
        ], boxes: [
            GeoBox(south: 38.5, north: 39.5, west: -9.5, east: -8.5), GeoBox(south: 39, north: 40, west: -10, east: -9),
            GeoBox(south: 38, north: 39, west: -9, east: -8), GeoBox(south: 39.1, north: 40, west: -10, east: -9),
            GeoBox(south: 38, north: 39, west: -8.9, east: -8), GeoBox(south: 30, north: 50, west: -20, east: 0),
            GeoBox(south: 38.2, north: 38.3, west: -9.8, east: -9.7), GeoBox(south: 30, north: 50, west: 170, east: -5),
            GeoBox(south: 30, north: 50, west: 170, east: -50), world,
            GeoBox(south: .nan, north: 39, west: -10, east: -9), GeoBox(south: 50, north: 60, west: .nan, east: 0),
        ])
        query("a box across the date line", view(0, 179.5, span: 2), points: [
            GeoPoint(latitude: 0, longitude: -179.8), GeoPoint(latitude: 0, longitude: 179),
            GeoPoint(latitude: 0, longitude: -179), GeoPoint(latitude: 0, longitude: 180),
            GeoPoint(latitude: 0, longitude: -180), GeoPoint(latitude: 0, longitude: 0),
            GeoPoint(latitude: 0, longitude: 178.5), GeoPoint(latitude: 0, longitude: -179.5),
        ], boxes: [
            GeoBox(south: 0, north: 0.5, west: -179.9, east: -179.6), GeoBox(south: 0, north: 0.5, west: -179, east: -177),
            GeoBox(south: 0, north: 0.5, west: 179.9, east: -179.9), GeoBox(south: 0, north: 0.5, west: 170, east: 175),
            GeoBox(south: 0, north: 0.5, west: 170, east: 178.5), world,
        ])
        query("a box as wide as the world", world, points: [
            GeoPoint(latitude: 0, longitude: 180), GeoPoint(latitude: 0, longitude: -180),
            GeoPoint(latitude: 90, longitude: 0), GeoPoint(latitude: -90, longitude: 0),
            GeoPoint(latitude: 90.00000000000001, longitude: 0), GeoPoint(latitude: 0, longitude: 180.00000000000003),
            GeoPoint(latitude: 0, longitude: 190),
        ], boxes: [
            GeoBox(south: 0, north: 1, west: 170, east: -170), GeoBox(south: 91, north: 92, west: 0, east: 1),
        ])
        query("a box of a single longitude", GeoBox(south: 0, north: 1, west: 10, east: 10), points: [
            GeoPoint(latitude: 0.5, longitude: 10), GeoPoint(latitude: 0.5, longitude: 10.000000000000002),
        ], boxes: [
            GeoBox(south: 0, north: 1, west: 10, east: 11), GeoBox(south: 0, north: 1, west: 9, east: 9.999999999999998),
        ])
        query("zeros of either sign are the same edge", GeoBox(south: 0.0, north: 1, west: 0.0, east: 1), points: [
            GeoPoint(latitude: -0.0, longitude: -0.0),
        ], boxes: [GeoBox(south: -1, north: -0.0, west: -1, east: -0.0)])
        query("a box from 0.0 to -0.0 is a single longitude, not the world", GeoBox(south: 0, north: 1, west: 0.0, east: -0.0),
              points: [GeoPoint(latitude: 0.5, longitude: 0), GeoPoint(latitude: 0.5, longitude: 5)],
              boxes: [GeoBox(south: 0, north: 1, west: 5, east: 6)])
        query("a box upside down holds no point but can meet a box",
              GeoBox(south: 1, north: 0, west: 0, east: 1), points: [GeoPoint(latitude: 0.5, longitude: 0.5)],
              boxes: [GeoBox(south: 0, north: 1, west: 0, east: 1)])
        query("a box with a longitude that is not a number answers from its latitudes first",
              GeoBox(south: 0, north: 1, west: .nan, east: 0), points: [GeoPoint(latitude: 5, longitude: 0)],
              boxes: [GeoBox(south: 5, north: 6, west: 0, east: 1)])
        query("a box with a latitude that is not a number holds nothing",
              GeoBox(south: .nan, north: 1, west: 0, east: 1), points: [GeoPoint(latitude: 0.5, longitude: 0.5)],
              boxes: [GeoBox(south: 0, north: 1, west: 0, east: 1)])
        query("a box past 180 that does not cross the date line needs no turn",
              GeoBox(south: 0, north: 1, west: 200, east: 300),
              points: [GeoPoint(latitude: 0.5, longitude: 250), GeoPoint(latitude: 0.5, longitude: 0)],
              boxes: [GeoBox(south: 0, north: 1, west: 290, east: 310)])

        let pointPairs: [(GeoPoint, GeoPoint)] = [
            (GeoPoint(latitude: 38.7, longitude: -9.1), GeoPoint(latitude: 38.7, longitude: -9.1)),
            (GeoPoint(latitude: 0.0, longitude: 0.0), GeoPoint(latitude: -0.0, longitude: -0.0)),
            (GeoPoint(latitude: .nan, longitude: 0), GeoPoint(latitude: .nan, longitude: 0)),
            (GeoPoint(latitude: 38.7, longitude: -9.1), GeoPoint(latitude: 38.7, longitude: -9.100000000000001)),
            (GeoPoint(latitude: 1, longitude: 2), GeoPoint(latitude: 2, longitude: 1)),
            (GeoPoint(latitude: .infinity, longitude: 0), GeoPoint(latitude: .infinity, longitude: 0)),
        ]
        let boxPairs: [(GeoBox, GeoBox)] = [
            (GeoBox(south: 38, north: 39, west: -10, east: -9), GeoBox(south: 38, north: 39, west: -10, east: -9)),
            (GeoBox(south: 0.0, north: 1, west: 0.0, east: 1), GeoBox(south: -0.0, north: 1, west: -0.0, east: 1)),
            (GeoBox(south: .nan, north: 1, west: 0, east: 1), GeoBox(south: .nan, north: 1, west: 0, east: 1)),
            (GeoBox(south: 0, north: 1, west: 0, east: 1), GeoBox(south: 0, north: 1, west: 0, east: 2)),
            (view(0, 179.5, span: 2), GeoBox(south: -1, north: 1, west: 178.5, east: -179.5)),
        ]
        spec.add("points and boxes are equal as their doubles are", call: "equals", input: [
            "points": .array(pointPairs.map { pair -> SpecValue in [pointValue(pair.0), pointValue(pair.1)] }),
            "boxes": .array(boxPairs.map { pair -> SpecValue in [boxValue(pair.0), boxValue(pair.1)] }),
        ], output: [
            "points": pointPairs.map { $0.0 == $0.1 }.spec, "boxes": boxPairs.map { $0.0 == $0.1 }.spec,
        ])

        func read(_ name: String, _ bytes: [UInt8]) {
            let output: SpecValue
            do {
                let map = try OverviewMap(data: Data(bytes))
                output = mapValue(map)
            } catch is OverviewMap.FormatError {
                output = ["error": "FormatError"]
            } catch {
                XCTFail("\(name): \(error)")
                return
            }
            spec.add(name, call: "read", input: ["file": hex(bytes).spec], output: output)
        }
        let railway: (kind: UInt8, points: [Point]) = (
            kind: 4, points: [(387_000, -91_000), (387_100, -91_250), (386_900, -91_000)]
        )
        read("reads lines, places and country names", file(
            lines: [railway],
            places: [(rank: 7, point: (385_667, -79_000), name: utf8("Évora"))],
            countries: [(first: 30, last: 80, point: (396_067, -82_718), name: utf8("Portugal"))]
        ))
        read("reads an empty map", file())
        read("reads the edges of the format", file(
            lines: [
                (kind: 5, points: [(900_000, 1_800_000), (900_000 - 32_768, 1_800_000 - 32_768), (899_999, 1_799_999)]),
                (kind: 1, points: [(-900_000, -1_800_000), (-900_000 + 32_767, -1_800_000 + 32_767)]),
                (kind: 2, points: [(-1, -1), (0, 0)]),
            ],
            places: [(rank: 255, point: (-900_000, 1_800_000), name: [])],
            countries: [
                (first: 0, last: 255, point: (900_000, -1_800_000), name: utf8("All")),
                (first: 17, last: 17, point: (0, 0), name: utf8("One")),
            ]
        ))
        let bom: [UInt8] = [0xEF, 0xBB, 0xBF]
        read("names are UTF-8, and one byte order mark at the start is left out", file(places: [
            (rank: 0, point: (0, 0), name: bom + utf8("Lisbon")),
            (rank: 0, point: (0, 0), name: bom),
            (rank: 0, point: (0, 0), name: bom + bom + utf8("Porto")),
            (rank: 0, point: (0, 0), name: utf8("Fa") + bom + utf8("ro")),
            (rank: 0, point: (0, 0), name: utf8("A\u{0}B")),
            (rank: 0, point: (0, 0), name: utf8("E\u{301}vora")),
            (rank: 0, point: (0, 0), name: utf8("\u{10FFFF}\u{FFFF}")),
            (rank: 0, point: (0, 0), name: utf8("東京")),
        ], countries: [(first: 17, last: 70, point: (0, 0), name: bom + utf8("Japan"))]))

        let line: (kind: UInt8, points: [Point]) = (kind: 1, points: [(0, 0), (10, 10)])
        let good = file(lines: [line])
        read("reads a file of one line", good)
        read("rejects a file without the magic", file(lines: [line], magic: "XXXX"))
        read("rejects a file of an older version", file(lines: [line], version: 1))
        read("rejects a file of a newer version", file(lines: [line], version: 3))
        read("rejects a file cut short", Array(good.dropLast()))
        read("rejects a file with a byte too many", good + [0])
        read("rejects an empty file", [])
        read("rejects the magic alone", utf8("SPOM"))
        read("rejects a line of no kind", file(lines: [(kind: 0, points: line.points)]))
        read("rejects a line of an unknown kind", file(lines: [(kind: 9, points: line.points)]))
        read("rejects a line of the kind after the last", file(lines: [(kind: 6, points: line.points)]))
        read("rejects a line of one point", file(lines: [(kind: 1, points: [(0, 0)])]))
        read("rejects a line of no points", file(lines: [(kind: 1, points: [])]))
        read("rejects a line beyond the north pole", file(lines: [(kind: 1, points: [(900_001, 0), (900_002, 0)])]))
        read("rejects a line that steps beyond the south pole", file(lines: [(kind: 1, points: [(-900_000, 0), (-900_001, 0)])]))
        read("rejects a line beyond 180", file(lines: [(kind: 1, points: [(0, 1_800_001), (0, 1_800_000)])]))
        read("rejects a line that steps beyond -180", file(lines: [(kind: 1, points: [(0, -1_800_000), (0, -1_800_001)])]))
        read("rejects a place beyond 180", file(places: [(rank: 0, point: (0, 1_800_001), name: utf8("Nowhere"))]))
        read("rejects a place beyond the south pole", file(places: [(rank: 0, point: (-900_001, 0), name: utf8("Nowhere"))]))
        read("rejects a place name that is not UTF-8", file(places: [(rank: 0, point: (0, 0), name: [0x4C, 0xFF])]))
        read("rejects a place name with a surrogate", file(places: [(rank: 0, point: (0, 0), name: [0xED, 0xA0, 0x80])]))
        read("rejects a place name in an overlong encoding", file(places: [(rank: 0, point: (0, 0), name: [0xC0, 0xAF])]))
        read("rejects a place name cut inside a character", file(places: [(rank: 0, point: (0, 0), name: [0x41, 0xC3])]))
        read("rejects a place name beyond U+10FFFF", file(places: [(rank: 0, point: (0, 0), name: [0xF4, 0x90, 0x80, 0x80])]))
        read("rejects a country name that is not UTF-8", file(countries: [(first: 17, last: 70, point: (0, 0), name: [0xFF])]))
        read("rejects zooms backwards", file(countries: [(first: 70, last: 17, point: (0, 0), name: utf8("Backwards"))]))
        read("rejects a country beyond the north pole",
             file(countries: [(first: 17, last: 70, point: (900_001, 0), name: utf8("Nowhere"))]))
        var longName = file(places: [(rank: 0, point: (0, 0), name: utf8("Abc"))])
        // The name's length, which comes before its 3 bytes and the 4 bytes of the count of countries.
        longName[longName.count - 4 - 3 - 1] = 50
        read("rejects a name longer than the file", longName)
        let start = utf8("SPOM") + [2]
        read("rejects a count of lines that only a signed reading makes small",
             start + littleEndian(0x8000_0000) + littleEndian(0) + littleEndian(0))
        read("rejects a count of places that only a signed reading makes small",
             start + littleEndian(0) + littleEndian(0xFFFF_FFFF) + littleEndian(0))
        read("rejects a count of country names that only a signed reading makes small",
             start + littleEndian(0) + littleEndian(0) + littleEndian(0x8000_0000))

        func lines(_ name: String, _ source: Source, in box: GeoBox, limit: Int? = nil) {
            var input: [(String, SpecValue)] = [source.field, ("box", boxValue(box))]
            if let limit {
                input.append(("limit", limit.spec))
            }
            let shown = limit.map { source.map.lines(in: box, limit: $0) } ?? source.map.lines(in: box)
            spec.add(name, call: "lines", input: .object(input), output: linesValue(shown))
        }
        func places(_ name: String, _ source: Source, in box: GeoBox, limit: Int) {
            spec.add(name, call: "places", input: .object([source.field, ("box", boxValue(box)), ("limit", limit.spec)]),
                     output: placesValue(source.map.places(in: box, limit: limit)))
        }
        func countryNames(_ name: String, _ source: Source, in box: GeoBox, zoom: Double) {
            spec.add(name, call: "countryNames",
                     input: .object([source.field, ("box", boxValue(box)), ("zoom", zoom.spec)]),
                     output: countryNamesValue(source.map.countryNames(in: box, zoom: zoom)))
        }
        // Kotlin's Int.MAX_VALUE, which a Kotlin caller passes for no limit where Swift passes Int.max.
        let noLimit = Int(Int32.max)

        let threeLines = try source(file(lines: [
            (kind: 1, points: [(387_000, -94_000), (388_000, -94_200)]),
            (kind: 5, points: [(387_000, -91_000), (388_000, -90_000)]),
            (kind: 4, points: [(356_800, 1_397_600), (356_900, 1_397_700)]),
        ]))
        lines("a coastline and a road in view", threeLines, in: view(38.7, -9.1, span: 1))
        lines("a view too wide to read roads and railways keeps only the coastline", threeLines, in: view(38.7, -9.1, span: 10))
        lines("a railway in view in Tokyo", threeLines, in: view(35.68, 139.77, span: 1))

        let square: [Point] = [(0, 0), (100, 100)]
        let fiveLines = try source(file(
            lines: [(kind: 1, points: square)] + Array(repeating: (kind: 2, points: square), count: 3)
                + [(kind: 3, points: square)]
        ))
        let small = view(0, 0, span: 1)
        lines("every kind fits under a limit of exactly their count", fiveLines, in: small, limit: 5)
        lines("a lake that does not fit is left out", fiveLines, in: small, limit: 4)
        lines("borders that do not fit are left out with the lake after them", fiveLines, in: small, limit: 3)
        lines("the coastline alone fits under a limit of one", fiveLines, in: small, limit: 1)
        lines("a limit of zero shows nothing", fiveLines, in: small, limit: 0)
        lines("a negative limit shows nothing", fiveLines, in: small, limit: -1)
        lines("no limit shows every kind", fiveLines, in: small, limit: noLimit)
        lines("the default limit holds a few lines", fiveLines, in: small)

        let tinyLines = try source(file(lines: [
            (kind: 1, points: [(0, 0), (900, 900)]),
            (kind: 1, points: [(0, 0), (1_100, 1_100)]),
            // A border running north is narrow, but tall enough to see.
            (kind: 2, points: [(0, 0), (20_000, 100)]),
            // Exactly a 400th of 40 degrees, tall and wide.
            (kind: 2, points: [(0, 0), (1_000, 0)]),
            (kind: 2, points: [(0, 0), (0, 1_000)]),
        ]))
        lines("a wide view leaves out lines too small to see", tinyLines, in: view(0, 0, span: 40))
        lines("a closer view shows the small lines", tinyLines, in: view(0, 0, span: 4))

        let detailed = try source(file(lines: [
            (kind: 1, points: [(0, 0), (10_000, 10_000)]),
            (kind: 4, points: [(0, 0), (10_000, 10_000)]),
            (kind: 5, points: [(0, 0), (10_000, 10_000)]),
        ]))
        lines("a view exactly the detail limit tall shows railways and roads", detailed,
              in: GeoBox(south: 0, north: 3, west: 0, east: 3))
        lines("a view just taller than the detail limit leaves them out", detailed,
              in: GeoBox(south: 0, north: 3.0000000000000004, west: 0, east: 3))

        let dateLine = try source(file(lines: [
            (kind: 1, points: [(0, 1_795_000), (1_000, 1_800_000)]),
            (kind: 1, points: [(0, -1_800_000), (1_000, -1_795_000)]),
            (kind: 1, points: [(0, 0), (1_000, 1_000)]),
        ]))
        lines("a view across the date line shows the lines on both sides", dateLine, in: view(0, 180, span: 2))
        lines("a view east of the date line shows the line there", dateLine,
              in: GeoBox(south: -1, north: 1, west: -180, east: -179))

        let fourPlaces = try source(file(places: [
            (rank: 0, point: (356_895, 1_396_917), name: utf8("Tokyo")),
            (rank: 2, point: (387_223, -91_393), name: utf8("Lisbon")),
            (rank: 7, point: (385_667, -79_000), name: utf8("Évora")),
            (rank: 10, point: (387_436, -86_428), name: utf8("Montijo")),
        ]))
        let portugal = view(38.5, -8.5, span: 2)
        places("the most important places in view", fourPlaces, in: portugal, limit: 2)
        places("a limit of zero names no place", fourPlaces, in: portugal, limit: 0)
        places("a limit of one names the most important", fourPlaces, in: portugal, limit: 1)
        places("a limit of exactly the places in view names them all", fourPlaces, in: portugal, limit: 3)
        places("no limit names every place in view", fourPlaces, in: portugal, limit: noLimit)
        let pacific = try source(file(places: [
            (rank: 0, point: (-181_000, 1_784_000), name: utf8("West")),
            (rank: 1, point: (-181_000, -1_799_000), name: utf8("East")),
            (rank: 2, point: (-181_000, 1_700_000), name: utf8("Far")),
        ]))
        places("places on both sides of the date line", pacific, in: view(-18, 180, span: 4), limit: noLimit)

        let twoCountries = try source(file(countries: [
            (first: 17, last: 70, point: (361_425, 1_384_422), name: utf8("Japan")),
            (first: 57, last: 100, point: (497_337, 60_776), name: utf8("Luxembourg")),
        ]))
        let wholeWorld = GeoBox.around(GeoPoint(latitude: 0, longitude: 0), latitudeSpan: 180, longitudeSpan: 360)
        countryNames("two levels further out than Natural Earth says: Japan from the whole world on", twoCountries,
                     in: wholeWorld, zoom: 0)
        countryNames("at zoom 4 both countries", twoCountries, in: wholeWorld, zoom: 4)
        countryNames("only the countries in view", twoCountries, in: view(36, 138, span: 20), zoom: 4)
        countryNames("closer in than zoom 5 none", twoCountries, in: wholeWorld, zoom: 5.5)
        let following = MapZoom.zoomLevel(span: MapZoom.offlineSpan, latitude: 49.6, points: 230)
        countryNames("none while the map follows", twoCountries, in: wholeWorld, zoom: following)
        countryNames("exactly zoom 5 still names, up to a last level exactly met", twoCountries, in: wholeWorld, zoom: 5)
        countryNames("just past zoom 5 none", twoCountries, in: wholeWorld, zoom: 5.000000000000001)
        countryNames("a first level exactly met names", twoCountries, in: wholeWorld, zoom: -0.3)
        countryNames("just before a first level does not", twoCountries, in: wholeWorld, zoom: -0.30000000000000016)
        countryNames("a zoom that is not a number names none", twoCountries, in: wholeWorld, zoom: .nan)
        countryNames("an infinitely far zoom names none", twoCountries, in: wholeWorld, zoom: -.infinity)

        // The map in the app, read where both sides find it, beside spec/.
        let path = "App/OverviewMap.dat"
        let url = Spec.directory.deletingLastPathComponent().appendingPathComponent(path)
        let inApp = Source(map: try OverviewMap(data: Data(contentsOf: url)), field: ("path", path.spec))
        let map = inApp.map
        var lineDigest = Digest()
        for line in map.lines {
            lineDigest.add(int: line.id)
            lineDigest.add(int: Int(line.kind.rawValue))
            lineDigest.add(int: line.points.count)
            for point in line.points {
                lineDigest.add(double: point.latitude)
                lineDigest.add(double: point.longitude)
            }
            for edge in [line.bounds.south, line.bounds.north, line.bounds.west, line.bounds.east] {
                lineDigest.add(double: edge)
            }
        }
        var placeDigest = Digest()
        for place in map.places {
            placeDigest.add(int: place.id)
            placeDigest.add(int: place.rank)
            placeDigest.add(text: place.name)
            placeDigest.add(double: place.point.latitude)
            placeDigest.add(double: place.point.longitude)
        }
        var countryNameDigest = Digest()
        for country in map.countryNames {
            countryNameDigest.add(int: country.id)
            countryNameDigest.add(text: country.name)
            countryNameDigest.add(double: country.point.latitude)
            countryNameDigest.add(double: country.point.longitude)
            countryNameDigest.add(double: country.zooms.lowerBound)
            countryNameDigest.add(double: country.zooms.upperBound)
        }
        let kinds = OverviewMap.Kind.allCases.map { kind in map.lines.filter { $0.kind == kind }.count }
        let points = map.lines.reduce(0) { $0 + $1.points.count }
        spec.add("the map in the app reads, every point and name of it", call: "summary",
                 input: .object([inApp.field]), output: [
            "lines": map.lines.count.spec, "kinds": kinds.spec, "points": points.spec,
            "places": map.places.count.spec, "countryNames": map.countryNames.count.spec,
            "firstLine": lineSample(map.lines[0]), "lastLine": lineSample(map.lines[map.lines.count - 1]),
            "firstPlace": placeSample(map.places[0]), "lastPlace": placeSample(map.places[map.places.count - 1]),
            "firstCountryName": countryNameSample(map.countryNames[0]),
            "lastCountryName": countryNameSample(map.countryNames[map.countryNames.count - 1]),
            "lineDigest": lineDigest.spec, "placeDigest": placeDigest.spec, "countryNameDigest": countryNameDigest.spec,
        ])

        let lisbon = view(38.72, -9.14, span: 0.6)
        let alps = view(46.5, 9, span: 3)
        let fiji = view(-17.5, 179.9, span: 4)
        let antarctica = GeoBox.around(GeoPoint(latitude: -90, longitude: 0), latitudeSpan: 30, longitudeSpan: 400)
        let eastAsia = GeoBox.around(GeoPoint(latitude: 24, longitude: 118), latitudeSpan: 67, longitudeSpan: 97)
        let wideWorld = GeoBox.around(GeoPoint(latitude: 10, longitude: 160), latitudeSpan: 170, longitudeSpan: 400)
        lines("the app's map around Lisbon has its coastline", inApp, in: lisbon)
        lines("the app's map exactly the detail limit tall shows railways and roads", inApp, in: view(38.72, -9.14, span: 3))
        lines("the app's map just over the detail limit leaves them out", inApp, in: view(38.72, -9.14, span: 3.5))
        lines("the app's map around Tokyo", inApp, in: view(35.68, 139.77, span: 1))
        lines("the app's map of the Alps has borders, lakes, railways and roads", inApp, in: alps)
        lines("the app's map across the date line at Fiji", inApp, in: fiji)
        lines("the app's map from the south pole", inApp, in: antarctica, limit: noLimit)
        lines("the app's map of East Asia keeps its coastlines", inApp, in: eastAsia)
        lines("the whole world without a limit has its coastlines", inApp, in: wideWorld, limit: noLimit)
        lines("the whole world has more coastlines than the default limit, so none", inApp, in: wideWorld)
        lines("the Atlantic under the default limit leaves out the lakes", inApp,
              in: GeoBox.around(GeoPoint(latitude: 0, longitude: -30), latitudeSpan: 100, longitudeSpan: 140))
        lines("the Indian Ocean under the default limit leaves out the borders and lakes", inApp,
              in: GeoBox.around(GeoPoint(latitude: 0, longitude: 60), latitudeSpan: 100, longitudeSpan: 140))

        places("the app's most important places around Lisbon", inApp, in: lisbon, limit: OverviewMap.placeLimit)
        places("the app's most important places in East Asia", inApp, in: eastAsia, limit: OverviewMap.placeLimit)
        places("the app's most important places of the world", inApp, in: wholeWorld, limit: OverviewMap.placeLimit)
        places("every place in the app", inApp, in: wholeWorld, limit: noLimit)
        places("the app's places on both sides of the date line", inApp, in: fiji, limit: OverviewMap.placeLimit)
        places("the app's places in Antarctica", inApp, in: antarctica, limit: OverviewMap.placeLimit)
        places("the app's one most important place in the Alps", inApp, in: alps, limit: 1)
        places("no place of the app's for a limit of zero", inApp, in: lisbon, limit: 0)

        countryNames("the app's countries named in the whole world", inApp, in: wholeWorld, zoom: 0)
        countryNames("the app's countries named at zoom 4", inApp, in: wholeWorld, zoom: 4)
        countryNames("the app's countries named at zoom 5", inApp, in: wholeWorld, zoom: 5)
        countryNames("none of the app's countries closer in than zoom 5", inApp, in: wholeWorld, zoom: 5.5)
        countryNames("the app's countries named around Japan", inApp, in: view(36, 138, span: 20), zoom: 4)
        countryNames("the app's countries named in East Asia", inApp, in: eastAsia, zoom: 3)

        // While the map follows, at its widest on the shortest map, no country's name shows. The Kotlin
        // test takes each zoom from its own MapZoom, whose cos and log2 may differ in the last bits: no
        // zoom here comes near a level where that would matter.
        var checked = 0
        var named: [String] = []
        for country in map.countryNames where abs(country.point.latitude) < 80 {
            checked += 1
            let zoom = MapZoom.zoomLevel(span: MapZoom.offlineSpan, latitude: country.point.latitude, points: 160)
            let view = GeoBox.around(country.point, latitudeSpan: 1, longitudeSpan: 1)
            named += map.countryNames(in: view, zoom: zoom).map(\.name)
        }
        spec.add("no country is named while the map follows", call: "following", input: [
            "path": path.spec, "latitudeBelow": 80.0.spec, "points": 160.0.spec, "span": 1.0.spec,
        ], output: ["checked": checked.spec, "named": named.spec])
        try spec.finish()
    }
}

/// FNV-1a over 64-bit words, which compares a long output with a short one: a single difference
/// always gives another digest, and several give the same one only by a chance too small to matter.
private struct Digest {
    private(set) var value: UInt64 = 0xcbf2_9ce4_8422_2325

    mutating func add(int: Int) {
        mix(UInt64(bitPattern: Int64(int)))
    }

    mutating func add(double: Double) {
        mix(double.bitPattern)
    }

    /// The count of the UTF-8 bytes, then each of them.
    mutating func add(text: String) {
        add(int: text.utf8.count)
        for byte in text.utf8 {
            mix(UInt64(byte))
        }
    }

    var spec: SpecValue {
        .string(String(value, radix: 16))
    }

    private mutating func mix(_ word: UInt64) {
        value = (value ^ word) &* 0x0000_0100_0000_01b3
    }
}
