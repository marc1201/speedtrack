import Foundation

/// A tracked path that the user chose to keep when tracking stopped, by Marc's word of 2026-12-05:
/// "add the option to locally save your tracked journeys". It keeps what the path held, each point
/// with its speed and altitude, and when tracking started and stopped, but no time per point.
struct Journey: Codable, Equatable, Identifiable {
    /// Degrees that the area shown spans at least each way, about a kilometre north to south, so
    /// that a short path is not zoomed in to a single street.
    static let minimumSpan = 0.01

    let id: UUID
    let startedAt: Date
    let endedAt: Date
    /// The stretches between pauses, as `RouteTrack` recorded them.
    let segments: [[RouteTrack.Point]]

    /// The path being tracked, ended at `endedAt`, or nil while it has no line to draw.
    init?(route: RouteTrack, endedAt: Date, id: UUID = UUID()) {
        guard route.hasPath, let startedAt = route.startedAt else { return nil }
        self.id = id
        self.startedAt = startedAt
        self.endedAt = endedAt
        segments = route.segments.filter { !$0.isEmpty }
    }

    /// Metres along the path. The gaps that pauses leave do not count.
    var distance: Double {
        segments.reduce(0) { total, stretch in
            zip(stretch, stretch.dropFirst()).reduce(total) { $0 + $1.0.position.distance(to: $1.1.position) }
        }
    }

    /// The fastest point, in metres per second, nil if no point had a speed.
    var topSpeed: Double? {
        segments.joined().compactMap(\.speed).max()
    }

    /// The area to show the whole path in.
    var area: GeoBox {
        let box = GeoBox.enclosing(segments.joined().map(\.position))
        let latitudeGrowth = max(0, Self.minimumSpan - (box.north - box.south)) / 2
        let longitudeGrowth = max(0, Self.minimumSpan - (box.east - box.west)) / 2
        return GeoBox(
            south: box.south - latitudeGrowth,
            north: box.north + latitudeGrowth,
            west: box.west - longitudeGrowth,
            east: box.east + longitudeGrowth
        )
    }

    /// The path for a map to draw.
    var route: RouteTrack {
        RouteTrack(finished: segments)
    }

    /// The distance and the top speed, for the list of journeys. A pace shows its system's speed,
    /// as the trends do.
    func summary(in unit: SpeedUnit, locale: Locale) -> String {
        let distance = unit.distanceLabel(meters: distance, locale: locale)
        guard let topSpeed else { return distance }
        return "\(distance), top speed \(unit.rateLabel(metersPerSecond: topSpeed))"
    }
}

/// The saved journeys, one JSON file each, named by its id, in a folder of the app's own. Nothing
/// else reads or sends them. The folder is part of the iPhone's backup, like the app's settings,
/// and on the iPhone each file stays locked while the phone is.
struct JourneyStore {
    let directory: URL

    private static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        return encoder
    }()

    private static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }()

    func save(_ journey: Journey) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var options: Data.WritingOptions = .atomic
        #if os(iOS)
        options.insert(.completeFileProtection)
        #endif
        try Self.encoder.encode(journey).write(to: file(for: journey), options: options)
    }

    /// Every journey that can be read, newest first. A file that cannot be read is left alone.
    func load() -> [Journey] {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
        return files
            .filter { $0.pathExtension == "json" }
            .compactMap { file in try? Self.decoder.decode(Journey.self, from: Data(contentsOf: file)) }
            .sorted { $0.startedAt > $1.startedAt }
    }

    /// Removes a journey's file. One that is already gone counts as removed.
    func delete(_ journey: Journey) throws {
        let file = file(for: journey)
        guard FileManager.default.fileExists(atPath: file.path) else { return }
        try FileManager.default.removeItem(at: file)
    }

    private func file(for journey: Journey) -> URL {
        directory.appendingPathComponent("\(journey.id.uuidString).json")
    }
}
