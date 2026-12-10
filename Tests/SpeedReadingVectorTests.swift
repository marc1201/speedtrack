import XCTest
@testable import SpeedTrack

/// The golden vectors of SpeedReading.swift, spec/SpeedReading.json, which the Kotlin port in
/// android/logic must match: SpeedUnit, SpeedReading, Speedometer and TopSpeedStore, with the cases
/// of SpeedReadingTests and SpeedometerTests, every branch, and the edges of each. Labels for a
/// locale use en_US, en_GB, de_DE and fr_FR, with negative numbers only in en_US and de_DE, and no
/// tie that only ICU's shortest decimal decides. VectorSupport.swift says how they are written and
/// checked.
final class SpeedReadingVectorTests: XCTestCase {
    /// One call in a case of a speedometer, of its store or of the store's defaults, at a time in
    /// seconds since 2001.
    private enum Step {
        /// A new speedometer, as when the app starts, which loads the top speed from the case's store
        /// at `now`. Without a store `now` is nil and the speedometer is `Speedometer()`.
        case start(now: Double?)
        case record(Double, at: Double, still: Bool = false)
        case forgetLocation
        case shown(SpeedUnit, at: Double)
        case topSpeedLine(SpeedUnit, at: Double)
        /// The speedometer's newest fix, last speed and top speed.
        case state
        case save(Double, at: Double)
        case load(at: Double)
        /// A value in the defaults as a broken write may leave it.
        case set(String, Double)
        case remove(String)
        /// Everything in the defaults' domain.
        case stored
    }

    private let suiteName = "SpeedTrackTests.SpeedReadingVectors"

    private func value(_ reading: SpeedReading) -> SpecValue {
        [
            "metersPerSecond": reading.metersPerSecond.spec,
            "measuredAt": reading.measuredAt.timeIntervalSinceReferenceDate.spec,
        ]
    }

    private func date(_ seconds: Double) -> Date {
        Date(timeIntervalSinceReferenceDate: seconds)
    }

    func testVectors() throws {
        var spec = Spec("SpeedReading")
        spec.add("the constants", call: "constants", input: [:], output: [
            "unknownLabel": SpeedReading.unknownLabel.spec, "unknown": value(SpeedReading.unknown),
            "maximumAge": SpeedReading.maximumAge.spec, "locationMaximumAge": SpeedReading.locationMaximumAge.spec,
            "standstillSpeed": SpeedReading.standstillSpeed.spec, "speedKey": TopSpeedStore.speedKey.spec,
            "timeKey": TopSpeedStore.timeKey.spec,
        ])

        // MARK: - SpeedUnit

        spec.add("every unit with its raw value, title and rate unit, in Swift's order", call: "units", input: [:],
                 output: ["units": .array(SpeedUnit.allCases.map { unit -> SpecValue in
                     ["rawValue": unit.rawValue.spec, "title": unit.title.spec, "rateUnit": unit.rateUnit.rawValue.spec]
                 })])
        let rawValues = [
            "kilometersPerHour", "metersPerSecond", "milesPerHour", "minutesPerKilometer", "minutesPerMile", "",
            "kmh", "km/h", "KilometersPerHour", "milesPerHour ",
        ]
        spec.add("a raw value gives its unit, and anything else none", call: "rawValue",
                 input: ["rawValues": rawValues.spec],
                 output: ["units": rawValues.map { SpeedUnit(rawValue: $0)?.rawValue }.spec])

        let identifiers = ["en_US", "es_US", "en_GB", "de_DE", "pt_PT", "fr_FR", "en_IE", "en_CA", "en_DE", "ja_JP"]
        let systems = identifiers.map { identifier -> SpecValue in
            ["locale": identifier.spec, "measurementSystem": Locale(identifier: identifier).measurementSystem.identifier.spec]
        }
        spec.add("the default unit is mph where the locale measures in miles", call: "default",
                 input: ["locales": .array(systems)],
                 output: ["units": identifiers.map { SpeedUnit.default(for: Locale(identifier: $0)).rawValue }.spec])

        /// The labels of `values` in each of `units`, by unit.
        func labels(_ name: String, call: String, _ units: [SpeedUnit], _ values: [Double],
                    _ label: (SpeedUnit, Double) -> String) {
            spec.add(name, call: call,
                     input: ["units": units.map(\.rawValue).spec, "values": values.spec],
                     output: ["labels": .object(units.map { unit in (unit.rawValue, values.map { label(unit, $0) }.spec) })])
        }
        let speeds: [Double] = [
            0, -0.0, 0.25, 0.35, 0.45, 0.6, 1.25, 2.5, 10, 26.8224, 30, 1_000 / 359.7, 241.66666666666666, 340.29, -10,
            .nan, .infinity, -.infinity,
        ]
        labels("a speed rounds its exact value, a tie to even, and keeps a minus", call: "label",
               [.kilometersPerHour, .metersPerSecond, .milesPerHour], speeds) { $0.label(metersPerSecond: $1) }
        // A pace of -0.0 is 1000 / -0.0, minus infinity, which passes the guard and stops the app in Int().
        let paces: [Double] = [
            0, 0.1, 1 / 6, 0.16667, 0.1667, 0.2, 1, 1_000 / 359.7, 1_000 / 359.5, 2.5, 1_609.344 / 400,
            1_000 / 59.5, 3, 10, 26.8224, 1e300, .nan, .infinity, -.infinity, -2.5, -1_000 / 365,
        ]
        labels("a pace rounds before it splits, and none is slower than 100 minutes", call: "label",
               [.minutesPerKilometer, .minutesPerMile], paces) { $0.label(metersPerSecond: $1) }
        labels("a rate shows a pace as its system's speed", call: "rateLabel", SpeedUnit.allCases,
               [0, 1.25, 2.5, 5, 26.8224, 241.66666666666666, 1_000 / 359.7]) { $0.rateLabel(metersPerSecond: $1) }

        /// The labels of `values` for a locale in every unit, with plain spaces.
        func localized(_ call: String, _ identifier: String, _ values: [Double], _ which: String = "",
                       _ label: (SpeedUnit, Double, Locale) -> String) {
            let locale = Locale(identifier: identifier)
            let labels = SpeedUnit.allCases.map { unit -> (String, SpecValue) in
                (unit.rawValue, values.map { normalizedSpaces(label(unit, $0, locale)) }.spec)
            }
            spec.add("\(call) in \(identifier)\(which)", call: call,
                     input: ["locale": identifier.spec, "values": values.spec], output: ["labels": .object(labels)])
        }
        for identifier in ["en_US", "en_GB", "de_DE", "fr_FR"] {
            localized("altitudeLabel", identifier,
                      [0, 0.4, 12.4, 12.5, 99.5, 1_000, 3_048, 10_970, 10_972.8, 12_496.8, 123_456.7]) {
                $0.altitudeLabel(meters: $1, locale: $2)
            }
            localized("climbLabel", identifier, [0, 0.2, 0.254, 0.5, 2.4, 2.5, 5.08, 10, 30, 76.2]) {
                $0.climbLabel(metersPerSecond: $1, locale: $2)
            }
            localized("distanceLabel", identifier, [
                0, 40, 60, 1_234, 12_345.6, 99_940, 99_960, 100_000, 100_400, 100_600, 160_900, 160_934.4, 1_000_000,
                1_234_567, 123_456_789,
            ]) { $0.distanceLabel(meters: $1, locale: $2) }
        }
        for identifier in ["en_US", "de_DE"] {
            // Int() of a rounded -0.4 is 0, which has no minus.
            localized("altitudeLabel", identifier, [-0.4, -0.6, -12.5, -430.5, -1_234.5], " below zero") {
                $0.altitudeLabel(meters: $1, locale: $2)
            }
            localized("climbLabel", identifier, [-0.4, -0.5, -2.5, -5.08, -30], " below zero") {
                $0.climbLabel(metersPerSecond: $1, locale: $2)
            }
            localized("distanceLabel", identifier, [-40, -1_500, -160_934.4], " below zero") {
                $0.distanceLabel(meters: $1, locale: $2)
            }
        }

        // MARK: - SpeedReading

        /// A reading and what it says at some times, each in a unit.
        func reading(_ name: String, _ rawSpeed: Double, at measuredAt: Double = 1_000, still: Bool = false,
                     _ queries: [(Double, SpeedUnit)]) {
            let reading = SpeedReading(rawSpeed: rawSpeed, measuredAt: date(measuredAt), deviceIsStill: still)
            let answers = queries.map { query -> SpecValue in
                let now = date(query.0)
                return [
                    "currentSpeed": reading.currentSpeed(at: now).spec, "hasLocation": reading.hasLocation(at: now).spec,
                    "label": reading.label(in: query.1, at: now).spec,
                ]
            }
            let asked = queries.map { query -> SpecValue in ["at": query.0.spec, "unit": query.1.rawValue.spec] }
            spec.add(name, call: "reading",
                     input: [
                         "rawSpeed": rawSpeed.spec, "measuredAt": measuredAt.spec, "deviceIsStill": still.spec,
                         "queries": .array(asked),
                     ],
                     output: [
                         "metersPerSecond": reading.metersPerSecond.spec,
                         "measuredAt": reading.measuredAt.timeIntervalSinceReferenceDate.spec, "queries": .array(answers),
                     ])
        }
        let everyUnit = SpeedUnit.allCases.map { (1_000.0, $0) }
        reading("a negative speed is unknown in every unit", -1, everyUnit)
        reading("a speed that is not a number is unknown", .nan, [(1_000, .kilometersPerHour)])
        reading("an infinite speed is unknown", .infinity, [(1_000, .kilometersPerHour)])
        reading("a negative infinite speed is unknown", -.infinity, [(1_000, .kilometersPerHour)])
        let distantPast = Date.distantPast.timeIntervalSinceReferenceDate
        reading("the unknown reading shows nothing, even at its own time", -1, at: distantPast,
                [(distantPast, .kilometersPerHour), (1_000, .kilometersPerHour)])
        reading("a reading is current for five seconds and has a location for thirty", 10, [
            (1_000, .kilometersPerHour), (1_005, .kilometersPerHour), (1_005.0.nextUp, .kilometersPerHour),
            (1_005.1, .kilometersPerHour), (1_030, .kilometersPerHour), (1_030.0.nextUp, .kilometersPerHour),
            (1_030.1, .kilometersPerHour), (990, .kilometersPerHour),
        ])
        reading("zero is a valid speed but has no pace", 0, everyUnit)
        reading("a low speed on a still device is zero", 0.6, still: true, [(1_000, .metersPerSecond)])
        reading("a low speed on a moving device is kept", 0.6, [(1_000, .metersPerSecond)])
        reading("a real speed on a still device is kept", 30, still: true, [(1_000, .kilometersPerHour)])
        reading("stillness never invents a speed", -1, still: true, [(1_000, .kilometersPerHour)])
        reading("exactly the standstill speed is real on a still device", 1, still: true, [(1_000, .metersPerSecond)])
        reading("just under the standstill speed is zero on a still device", 0.999_999_999_999_999_9, still: true,
                [(1_000, .metersPerSecond)])
        reading("minus zero is zero on a moving device, with no minus and no pace", -0.0, everyUnit)
        reading("minus zero on a still device is zero", -0.0, still: true, everyUnit)
        reading("times in 2026 round as in Swift", 241.666_666_666_666_66, at: 818_496_000.3, [
            (818_496_005.3, .kilometersPerHour), (818_496_005.4, .kilometersPerHour),
            (818_496_030.3, .kilometersPerHour), (818_496_030.4, .kilometersPerHour),
        ])
        reading("a time that is not a number is neither current nor placed", 10, [(.nan, .kilometersPerHour)])
        reading("a reading at a time that is not a number is never current", 10, at: .nan, [(1_000, .kilometersPerHour)])

        typealias Raw = (speed: Double, at: Double, still: Bool)
        let pairs: [(Raw, Raw)] = [
            ((10, 1_000, false), (10, 1_000, false)), ((10, 1_000, false), (10, 1_001, false)),
            ((10, 1_000, false), (11, 1_000, false)), ((-0.0, 1_000, false), (0, 1_000, false)),
            ((0, -0.0, false), (0, 0, false)), ((-1, 1_000, false), (.nan, 1_000, false)),
            ((-1, 1_000, false), (0, 1_000, false)), ((0.6, 1_000, true), (0, 1_000, false)),
            ((-1, distantPast, false), (-1, distantPast, true)), ((10, .nan, false), (10, .nan, false)),
        ]
        func make(_ raw: Raw) -> SpeedReading {
            SpeedReading(rawSpeed: raw.speed, measuredAt: date(raw.at), deviceIsStill: raw.still)
        }
        func given(_ raw: Raw) -> SpecValue {
            ["rawSpeed": raw.speed.spec, "measuredAt": raw.at.spec, "deviceIsStill": raw.still.spec]
        }
        XCTAssertEqual(make((-1, distantPast, false)), .unknown)
        spec.add("readings are equal when their speeds and times are, as numbers", call: "equality",
                 input: ["pairs": .array(pairs.map { .array([given($0.0), given($0.1)]) })],
                 output: ["equal": pairs.map { make($0.0) == make($0.1) }.spec])

        // MARK: - Speedometer and TopSpeedStore

        /// One speedometer, with a store when `store` is true, given `steps` in order in a calendar of
        /// `timeZone`. The input holds each step and the output its result, null for a change.
        func speedometer(_ name: String, timeZone: String = "UTC", store hasStore: Bool = false, _ steps: [Step]) {
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = TimeZone(identifier: timeZone)!
            let defaults = UserDefaults(suiteName: suiteName)!
            defaults.removePersistentDomain(forName: suiteName)
            defer { defaults.removePersistentDomain(forName: suiteName) }
            let store = hasStore ? TopSpeedStore(defaults: defaults) : nil
            var speedometer = Speedometer()
            var input: [SpecValue] = []
            var output: [SpecValue] = []
            for step in steps {
                switch step {
                case let .start(now):
                    speedometer = now.map { Speedometer(store: store, now: date($0)) } ?? Speedometer(store: store)
                    input.append(["start": now.spec])
                    output.append(.null)
                case let .record(speed, at, still):
                    let reading = SpeedReading(rawSpeed: speed, measuredAt: date(at), deviceIsStill: still)
                    speedometer.record(reading, calendar: calendar)
                    input.append(["record": ["rawSpeed": speed.spec, "measuredAt": at.spec, "deviceIsStill": still.spec]])
                    output.append(.null)
                case .forgetLocation:
                    speedometer.forgetLocation()
                    input.append(["forgetLocation": true])
                    output.append(.null)
                case let .shown(unit, at):
                    let shown = speedometer.shown(in: unit, at: date(at))
                    input.append(["shown": ["unit": unit.rawValue.spec, "at": at.spec]])
                    output.append(["label": shown.label.spec, "isCurrent": shown.isCurrent.spec])
                case let .topSpeedLine(unit, at):
                    input.append(["topSpeedLine": ["unit": unit.rawValue.spec, "at": at.spec]])
                    output.append(speedometer.topSpeedLine(in: unit, at: date(at), calendar: calendar).spec)
                case .state:
                    input.append(["state": true])
                    output.append([
                        "latest": value(speedometer.latest), "lastSpeed": value(speedometer.lastSpeed),
                        "topSpeed": value(speedometer.topSpeed),
                    ])
                case let .save(speed, at):
                    store!.save(SpeedReading(rawSpeed: speed, measuredAt: date(at)))
                    input.append(["save": ["rawSpeed": speed.spec, "measuredAt": at.spec]])
                    output.append(.null)
                case let .load(at):
                    input.append(["load": at.spec])
                    output.append(value(store!.load(at: date(at))))
                case let .set(key, number):
                    defaults.set(number, forKey: key)
                    input.append(["set": ["key": key.spec, "value": number.spec]])
                    output.append(.null)
                case let .remove(key):
                    defaults.removeObject(forKey: key)
                    input.append(["remove": key.spec])
                    output.append(.null)
                case .stored:
                    let domain = defaults.persistentDomain(forName: suiteName) ?? [:]
                    input.append(["stored": true])
                    output.append(.object(domain.keys.sorted().map { ($0, ((domain[$0] as? Double) ?? .nan).spec) }))
                }
            }
            spec.add(name, call: "speedometer",
                     input: ["timeZone": timeZone.spec, "store": hasStore.spec, "steps": .array(input)],
                     output: ["steps": .array(output)])
        }

        let kmh = SpeedUnit.kilometersPerHour
        speedometer("nothing measured shows nothing", [.start(now: nil), .shown(kmh, at: 1_000), .state])
        speedometer("a fresh speed is current", [.start(now: nil), .record(10, at: 1_000), .shown(kmh, at: 1_005), .state])
        speedometer("an old speed stays but is not current", [
            .start(now: nil), .record(10, at: 1_000), .shown(kmh, at: 1_005.1), .shown(kmh, at: 4_600),
        ])
        speedometer("a fix without a speed keeps the last speed", [
            .start(now: nil), .record(10, at: 1_000), .record(-1, at: 1_001), .shown(kmh, at: 1_001), .state,
        ])
        speedometer("a new speed replaces the last one", [
            .start(now: nil), .record(10, at: 1_000), .record(5, at: 1_001), .shown(kmh, at: 1_001),
        ])
        speedometer("a standstill is a last speed too", [
            .start(now: nil), .record(0, at: 1_000), .record(-1, at: 1_001), .shown(kmh, at: 1_001),
        ])
        speedometer("losing permission keeps the last speed", [
            .start(now: nil), .record(10, at: 1_000), .forgetLocation, .shown(kmh, at: 1_000), .state,
        ])
        speedometer("the last speed follows the unit", [
            .start(now: nil), .record(2.5, at: 1_000), .shown(.minutesPerKilometer, at: 1_060),
            .shown(.metersPerSecond, at: 1_060), .shown(.milesPerHour, at: 1_060), .shown(.minutesPerMile, at: 1_060),
        ])
        speedometer("a still device shows a standstill", [
            .start(now: nil), .record(0.6, at: 1_000, still: true), .shown(.metersPerSecond, at: 1_000), .state,
        ])

        // Days in UTC unless a case names a zone. Noon on 1 January 2001, UTC.
        let noon = 43_200.0
        func hours(_ hours: Double) -> Double { noon + hours * 3_600 }
        speedometer("no speed yet has no top speed", [.start(now: nil), .topSpeedLine(kmh, at: noon)])
        speedometer("the top speed is the highest of the day", [
            .start(now: nil), .record(10, at: hours(0)), .record(20, at: hours(1)), .record(15, at: hours(2)),
            .record(-1, at: hours(3)), .topSpeedLine(kmh, at: hours(4)), .state,
        ])
        speedometer("the top speed starts over on a new day", [
            .start(now: nil), .record(20, at: hours(0)), .record(5, at: hours(12.5)), .topSpeedLine(kmh, at: hours(13)),
            .state,
        ])
        speedometer("yesterday's top speed is not shown today", [
            .start(now: nil), .record(20, at: hours(0)), .topSpeedLine(kmh, at: hours(11.9)),
            .topSpeedLine(kmh, at: 86_399), .topSpeedLine(kmh, at: 86_399.999), .topSpeedLine(kmh, at: hours(12)),
        ])
        speedometer("an older day cannot replace today", [
            .start(now: nil), .record(5, at: hours(0)), .record(20, at: hours(-13)), .topSpeedLine(kmh, at: hours(0)),
            .state,
        ])
        speedometer("the top speed follows the unit", [
            .start(now: nil), .record(2.5, at: hours(0)), .topSpeedLine(.minutesPerKilometer, at: hours(0)),
            .topSpeedLine(.metersPerSecond, at: hours(0)), .topSpeedLine(.milesPerHour, at: hours(0)),
            .topSpeedLine(.minutesPerMile, at: hours(0)),
        ])
        speedometer("a standstill has a top speed but no top pace", [
            .start(now: nil), .record(0, at: hours(0)), .topSpeedLine(kmh, at: hours(0)),
            .topSpeedLine(.minutesPerKilometer, at: hours(0)),
        ])
        speedometer("the same speed again keeps the first time", [
            .start(now: nil), .record(20, at: hours(0)), .record(20, at: hours(1)), .state,
        ])
        speedometer("an earlier fix of the same day counts when it is faster", [
            .start(now: nil), .record(20, at: hours(2)), .record(30, at: hours(1)), .record(25, at: hours(3)), .state,
            .topSpeedLine(kmh, at: hours(4)),
        ])
        speedometer("an older fix starts the top speed, and a new day starts over even when slower", [
            .start(now: nil), .record(5, at: hours(-13)), .state, .record(3, at: hours(0)), .state,
        ])
        speedometer("a fix from tomorrow takes over", [
            .start(now: nil), .record(10, at: hours(0)), .record(5, at: hours(24)), .topSpeedLine(kmh, at: hours(0)),
            .topSpeedLine(kmh, at: hours(24)),
        ])
        // 17:30, 18:30 and 19:00 UTC on 1 June 2026, which is 23:00, 00:00 and 00:30 in Kolkata.
        speedometer("the day ends at midnight where the phone is", timeZone: "Asia/Kolkata", [
            .start(now: nil), .record(20, at: 802_027_800), .topSpeedLine(kmh, at: 802_031_340),
            .topSpeedLine(kmh, at: 802_031_400), .record(5, at: 802_033_200), .state,
            .topSpeedLine(kmh, at: 802_033_200),
        ])
        speedometer("in UTC the same moments share a day", [
            .start(now: nil), .record(20, at: 802_027_800), .topSpeedLine(kmh, at: 802_031_400),
            .record(5, at: 802_033_200), .state,
        ])
        // 00:30 EST and 23:30 EDT on 8 March 2026, a day of 23 hours, then 23:45, and 00:15 and 00:30
        // on 9 March.
        speedometer("the day of the clock change in New York", timeZone: "America/New_York", [
            .start(now: nil), .record(10, at: 794_640_600), .record(20, at: 794_719_800),
            .topSpeedLine(kmh, at: 794_720_700), .topSpeedLine(kmh, at: 794_722_500), .record(5, at: 794_722_500),
            .state, .topSpeedLine(kmh, at: 794_723_400),
        ])

        speedometer("nothing stored is no top speed", store: true, [.load(at: noon), .start(now: noon), .state, .stored])
        speedometer("the top speed outlasts the app", store: true, [
            .start(now: noon), .record(20, at: hours(0)), .start(now: hours(1)), .topSpeedLine(kmh, at: hours(1)), .state,
        ])
        speedometer("only a new top speed is stored", store: true, [
            .start(now: noon), .record(10, at: hours(0)), .stored, .record(20, at: hours(1)), .record(15, at: hours(2)),
            .record(-1, at: hours(3)), .stored, .load(at: hours(4)),
        ])
        speedometer("only the top speed and its time are stored", store: true, [
            .start(now: noon), .record(20, at: hours(0)), .record(10, at: hours(1)), .forgetLocation, .stored,
        ])
        speedometer("yesterday's stored top speed gives way to today", store: true, [
            .start(now: noon), .record(20, at: hours(0)), .start(now: hours(13)), .state, .topSpeedLine(kmh, at: hours(13)),
            .record(5, at: hours(13)), .load(at: hours(14)), .stored,
        ])
        speedometer("a top speed from the future is dropped", store: true, [
            .save(20, at: hours(2)), .load(at: noon), .start(now: noon), .state, .record(5, at: hours(0)),
            .topSpeedLine(kmh, at: hours(0)), .stored,
        ])
        speedometer("a top speed stored at this very moment counts", store: true, [
            .save(20, at: hours(0)), .load(at: hours(0)),
        ])
        speedometer("an invalid or half-stored top speed is none", store: true, [
            .set(TopSpeedStore.speedKey, -1), .set(TopSpeedStore.timeKey, noon), .load(at: noon),
            .remove(TopSpeedStore.speedKey), .load(at: noon), .stored,
        ])
        speedometer("a speed without a time is none", store: true, [
            .set(TopSpeedStore.speedKey, 20), .load(at: noon), .stored,
        ])
        speedometer("a stored standstill is a top speed", store: true, [
            .set(TopSpeedStore.speedKey, 0), .set(TopSpeedStore.timeKey, noon), .load(at: noon),
        ])
        speedometer("a reading without a speed is not saved", store: true, [
            .save(-1, at: noon), .stored, .load(at: noon),
        ])
        try spec.finish()
    }
}
