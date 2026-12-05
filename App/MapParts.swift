import CoreLocation
import SwiftUI

// What Apple's map and the MapLibre map share on screen.

extension GeoPoint {
    var coordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
    }
}

extension StrokeStyle {
    /// How Apple's map draws the path while tracking, in iOS's red, as `LibreStyle` does.
    static let route = StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round)
}

/// A short note at the top of the map.
struct MapCaption: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.caption)
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(.thinMaterial, in: Capsule())
            .padding(8)
    }
}

/// Shown once the user has moved the map, to make it follow the position again.
struct FollowButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "location.fill")
                .frame(width: 44, height: 44)
                .background(.thinMaterial, in: Circle())
        }
        .padding(8)
        .accessibilityLabel("Follow my position")
    }
}

/// The map chosen in Settings, which the speed's screen and a saved journey both show.
struct ChosenMap: View {
    /// The newest fix, and its speed in metres per second if it has one.
    let location: CLLocation?
    let speed: Double?
    let route: RouteTrack
    /// The area to show instead of following the position, for a saved journey.
    var area: GeoBox? = nil

    @AppStorage("map") private var map: MapChoice = .apple
    @EnvironmentObject private var countryMaps: CountryMapStore

    var body: some View {
        switch map {
        case .apple:
            PositionMap(location: location, speed: speed, route: route, area: area)
        case .outlines:
            LibreMap(location: location, speed: speed, route: route, countries: nil, area: area)
        case .openStreetMap:
            LibreMap(location: location, speed: speed, route: route, countries: countryMaps.readyFiles, area: area)
        }
    }
}
