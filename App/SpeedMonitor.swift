import CoreLocation
import CoreMotion
import Foundation

/// Follows the device's location and motion and publishes the current speed.
final class SpeedMonitor: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var speedometer = Speedometer(store: TopSpeedStore(defaults: .standard))
    @Published private(set) var access = LocationAccess.undecided
    /// The newest fix, for the map. Like every fix it stays in memory only.
    @Published private(set) var location: CLLocation?
    /// The direction, altitude and trends under the speed, from the fixes of the last half minute,
    /// which stay in memory only and are dropped whenever the app leaves the screen.
    @Published private(set) var instruments = TravelInstruments()
    /// The path while tracking, which stays in memory only, as `RouteTrack` describes.
    @Published private(set) var route = RouteTrack()

    private let manager = CLLocationManager()
    private let motion = CMMotionManager()
    private var stillness = StillnessDetector()
    private var isOnScreen = false

    override init() {
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        manager.activityType = .otherNavigation
        // A pause while standing still would turn a true 0 into "--".
        manager.pausesLocationUpdatesAutomatically = false
        refreshAccess()
        motion.deviceMotionUpdateInterval = 0.1
    }

    func start() {
        isOnScreen = true
        refreshAccess()
        follow()
        guard motion.isDeviceMotionAvailable else { return }
        motion.startDeviceMotionUpdates(to: .main) { [weak self] sample, _ in
            guard let self, let acceleration = sample?.userAcceleration else { return }
            self.stillness.record(x: acceleration.x, y: acceleration.y, z: acceleration.z, at: .now)
        }
    }

    func stop() {
        isOnScreen = false
        if route.state != .recording {
            manager.stopUpdatingLocation()
        }
        motion.stopDeviceMotionUpdates()
        stillness = StillnessDetector()
        instruments = TravelInstruments()
    }

    /// Fires when Precise Location changes too, when authorizationStatus stays the same.
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        refreshAccess()
        if access != .precise && access != .approximate {
            speedometer.forgetLocation()
            location = nil
            instruments = TravelInstruments()
        }
        // Without precise fixes the path cannot go on, so it waits, paused, and location no longer
        // goes on behind the screen.
        if access != .precise {
            pauseTracking()
            if !isOnScreen {
                manager.stopUpdatingLocation()
            }
        }
        // This also fires while the app is off screen, and start() is what decides.
        if isOnScreen {
            follow()
        }
    }

    func startTracking() {
        route.start()
        recordInBackground()
    }

    func pauseTracking() {
        route.pause()
        recordInBackground()
    }

    func resumeTracking() {
        route.resume()
        recordInBackground()
    }

    func stopTracking() {
        route.stop()
        recordInBackground()
    }

    /// While a path is recorded, location goes on when the app leaves the screen, by Marc's
    /// decision of 2026-12-05: the path then has no gap, and GPS keeps its signal, which on a plane
    /// takes long to find again. iOS shows meanwhile that the app uses location. Paused or stopped,
    /// location ends with the screen, as it did before.
    private func recordInBackground() {
        let recording = route.state == .recording
        manager.allowsBackgroundLocationUpdates = recording
        manager.showsBackgroundLocationIndicator = recording
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        // A negative accuracy marks invalid coordinates, and 0 is not expected either. In the
        // background iOS may hand over several fixes at once.
        for fix in locations where fix.horizontalAccuracy > 0 {
            let reading = SpeedReading(
                rawSpeed: fix.speed,
                measuredAt: fix.timestamp,
                deviceIsStill: stillness.isStill(at: fix.timestamp)
            )
            // Off screen, which happens only while a path is recorded, the speed still counts
            // towards the top speed, and the path keeps each point's speed and altitude, by Marc's
            // word of 2026-12-05.
            speedometer.record(reading)
            route.record(
                RouteTrack.Point(
                    position: GeoPoint(latitude: fix.coordinate.latitude, longitude: fix.coordinate.longitude),
                    speed: reading.metersPerSecond,
                    altitude: fix.verticalAccuracy > 0 && fix.altitude.isFinite ? fix.altitude : nil
                ),
                accuracy: fix.horizontalAccuracy
            )
            // The map's position and the instruments are for the screen only.
            guard isOnScreen else { continue }
            location = fix
            instruments.record(TravelInstruments.Sample(
                reading,
                altitude: fix.altitude,
                verticalAccuracy: fix.verticalAccuracy,
                course: fix.course,
                courseAccuracy: fix.courseAccuracy
            ))
        }
    }

    /// Core Location requires this method, but no error needs an answer here. A real denial also
    /// changes the permission, and after anything else the reading ages out if no fix follows.
    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}

    private func refreshAccess() {
        switch manager.authorizationStatus {
        case .notDetermined:
            access = .undecided
        case .restricted:
            access = .restricted
        case .authorizedWhenInUse, .authorizedAlways:
            access = manager.accuracyAuthorization == .fullAccuracy ? .precise : .approximate
        default:
            access = .denied
        }
    }

    /// Does what the current permission calls for. Starting updates while denied can make iOS
    /// prompt the user, and start() runs on every return to the screen.
    private func follow() {
        switch access {
        case .undecided:
            manager.requestWhenInUseAuthorization()
        case .approximate, .precise:
            manager.startUpdatingLocation()
        case .denied, .restricted:
            manager.stopUpdatingLocation()
        }
    }
}
