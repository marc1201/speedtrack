import MapKit
import SwiftUI

/// Apple's map under the speed. It follows the position and zooms with the speed, as `MapZoom`
/// describes. Dragging or pinching the map stops the following, and the button brings it back.
/// Without internet Apple's map shows only areas it loaded before, so the map then draws the
/// built-in overview on top. Given an area, as for a saved journey, it shows that area instead.
struct PositionMap: View {
    /// The newest fix, and its speed in metres per second if it has one.
    let location: CLLocation?
    let speed: Double?
    /// The path while tracking, or a saved journey's.
    let route: RouteTrack
    let area: GeoBox?

    @StateObject private var connectivity = Connectivity()
    @State private var camera: MapCameraPosition
    @State private var zoom = MapZoom()
    /// Where the map looks. Only the overview needs it, so a change must not redraw the view: a
    /// redraw while the map moves can take the map from the user's fingers.
    @State private var visible = VisibleArea()
    @State private var overviewLines: [OverviewMap.Line] = []
    @State private var overviewPlaces: [OverviewMap.Place] = []

    init(location: CLLocation?, speed: Double?, route: RouteTrack, area: GeoBox? = nil) {
        self.location = location
        self.speed = speed
        self.route = route
        self.area = area
        _camera = State(initialValue: area.map { .region($0.region) } ?? .userLocation(fallback: .automatic))
    }

    var body: some View {
        // Panning and zooming only: a map that cannot turn keeps north up.
        Map(position: $camera, interactionModes: [.pan, .zoom]) {
            if area == nil {
                UserAnnotation()
            }
            ForEach(overviewLines) { line in
                MapPolyline(coordinates: line.points.map(\.coordinate))
                    .stroke(line.kind.color, style: line.kind.stroke)
            }
            ForEach(Array(route.segments.enumerated()), id: \.offset) { _, stretch in
                MapPolyline(coordinates: stretch.map(\.position.coordinate))
                    .stroke(.red, style: .route)
            }
            ForEach(overviewPlaces) { place in
                Annotation(place.name, coordinate: place.point.coordinate) {
                    Circle()
                        .fill(.secondary)
                        .frame(width: 6, height: 6)
                }
            }
        }
        .mapStyle(.standard(pointsOfInterest: .excludingAll))
        .onMapCameraChange { context in
            let center = context.region.center
            visible.box = .around(
                GeoPoint(latitude: center.latitude, longitude: center.longitude),
                latitudeSpan: context.region.span.latitudeDelta * OverviewMap.margin,
                longitudeSpan: context.region.span.longitudeDelta * OverviewMap.margin
            )
            showOverview()
        }
        .onChange(of: location, initial: true) { follow() }
        .onChange(of: connectivity.isOffline) {
            follow()
            showOverview()
        }
        // The map's bottom corners hold Apple's logo and legal link, which must stay visible.
        .overlay(alignment: .topLeading) {
            if connectivity.isOffline {
                MapCaption(text: "No internet: built-in map")
            }
        }
        .overlay(alignment: .topTrailing) {
            if camera.positionedByUser && area == nil {
                FollowButton {
                    camera = .userLocation(fallback: .automatic)
                    follow()
                }
            }
        }
        .task {
            // Read the overview now, so a lost signal does not wait for it.
            await Task.detached(priority: .utility) { _ = OverviewMap.bundled }.value
        }
    }

    private func follow() {
        guard !camera.positionedByUser, let location else { return }
        let span = zoom.span(
            speed: speed,
            accuracy: location.horizontalAccuracy,
            offline: connectivity.isOffline
        )
        withAnimation {
            camera = .region(MKCoordinateRegion(
                center: location.coordinate,
                latitudinalMeters: span,
                longitudinalMeters: span
            ))
        }
    }

    /// Online, Apple's map is better than the overview, whose lines would sit beside Apple's. The
    /// lists change only when they must, since every change redraws the map.
    private func showOverview() {
        guard connectivity.isOffline, let box = visible.box else {
            if !overviewLines.isEmpty { overviewLines = [] }
            if !overviewPlaces.isEmpty { overviewPlaces = [] }
            return
        }
        overviewLines = OverviewMap.bundled.lines(in: box)
        overviewPlaces = OverviewMap.bundled.places(in: box, limit: OverviewMap.placeLimit)
    }
}

private extension GeoBox {
    /// The region that shows the box with a margin around it.
    var region: MKCoordinateRegion {
        MKCoordinateRegion(
            center: CLLocationCoordinate2D(latitude: (south + north) / 2, longitude: (west + east) / 2),
            span: MKCoordinateSpan(
                latitudeDelta: min((north - south) * 1.2, 180),
                longitudeDelta: min((east - west) * 1.2, 360)
            )
        )
    }
}

/// Held by reference, so that setting it does not redraw the view.
private final class VisibleArea {
    var box: GeoBox?
}

private extension OverviewMap.Kind {
    var color: Color {
        switch self {
        case .coastline, .lake: .blue
        case .border: .purple
        case .railway: .brown
        case .road: .orange
        }
    }

    var stroke: StrokeStyle {
        switch self {
        case .coastline, .lake: StrokeStyle(lineWidth: 1.5)
        case .border: StrokeStyle(lineWidth: 1.5, dash: [6, 4])
        case .railway: StrokeStyle(lineWidth: 2, dash: [2, 3])
        case .road: StrokeStyle(lineWidth: 2)
        }
    }
}
