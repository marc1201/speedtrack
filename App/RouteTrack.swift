import Foundation

/// The path taken while tracking, which the map draws. Start begins it, a pause leaves a gap that
/// the line does not cross, and Stop removes it. It stays in memory only, so it is also gone when
/// iOS ends the app: saving a path comes later, by Marc's word of 2026-12-05.
struct RouteTrack {
    enum State {
        case off, recording, paused
    }

    /// Where a fix was, with its speed and altitude, which a saved path is to keep too (Marc,
    /// 2026-12-05).
    struct Point: Equatable {
        let position: GeoPoint
        /// Metres per second, nil without a valid speed.
        let speed: Double?
        /// Metres above sea level, from GPS, nil without a valid altitude.
        let altitude: Double?
    }

    /// Metres of horizontal accuracy beyond which a fix is left out, so that a poor fix after a
    /// tunnel, or an approximate one, draws no spike.
    static let worstAccuracy = 50.0
    /// Metres a fix must lie from the last point, so that a phone standing still adds none.
    static let minimumStep = 10.0
    /// Points kept at most, so that a long flight still draws quickly. Past it every second point
    /// goes, which halves the detail of the path so far but keeps its shape and the ends of each
    /// stretch.
    static let pointLimit = 5_000

    private(set) var state = State.off
    /// The stretches recorded, oldest first, each drawn as a line of its own.
    private(set) var segments: [[Point]] = []
    /// Goes up whenever the path changes, so that a map redraws it only then.
    private(set) var revision = 0
    private var pointCount = 0

    mutating func start() {
        guard state == .off else { return }
        state = .recording
        segments = [[]]
    }

    mutating func pause() {
        guard state == .recording else { return }
        state = .paused
    }

    mutating func resume() {
        guard state == .paused else { return }
        state = .recording
        if segments.last?.isEmpty == false {
            segments.append([])
        }
    }

    mutating func stop() {
        guard state != .off else { return }
        state = .off
        segments = []
        pointCount = 0
        revision += 1
    }

    /// Adds a fix taken within `accuracy` metres.
    mutating func record(_ point: Point, accuracy: Double) {
        guard state == .recording, accuracy > 0, accuracy <= Self.worstAccuracy,
              let stretch = segments.indices.last
        else { return }
        if let last = segments[stretch].last, last.position.distance(to: point.position) < Self.minimumStep {
            return
        }
        segments[stretch].append(point)
        pointCount += 1
        if pointCount > Self.pointLimit {
            thin()
        }
        revision += 1
    }

    /// Drops every second point of each stretch, keeping its first and last.
    private mutating func thin() {
        segments = segments.map { points in
            guard points.count > 2 else { return points }
            return stride(from: 0, to: points.count - 1, by: 2).map { points[$0] } + [points[points.count - 1]]
        }
        pointCount = segments.reduce(0) { $0 + $1.count }
    }
}

extension GeoPoint {
    /// Metres along the Earth's surface to another point, on a sphere of the Earth's mean radius:
    /// within half a percent, which is plenty between two fixes.
    func distance(to other: GeoPoint) -> Double {
        let radian = Double.pi / 180
        let latitudeChange = (other.latitude - latitude) * radian
        let longitudeChange = (other.longitude - longitude) * radian
        let haversine = sin(latitudeChange / 2) * sin(latitudeChange / 2)
            + cos(latitude * radian) * cos(other.latitude * radian)
            * sin(longitudeChange / 2) * sin(longitudeChange / 2)
        return 2 * 6_371_000 * asin(min(1, haversine.squareRoot()))
    }
}
