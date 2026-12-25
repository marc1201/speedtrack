# Speedtrack

A small native iOS app that shows how fast the device is moving and where it is on a map, using
SwiftUI, CoreLocation, CoreMotion, MapKit and [MapLibre Native](https://maplibre.org). Under the
speed a compass shows the direction of travel, with the altitude and whether altitude and speed are
rising or falling, all from GPS. Start tracking draws the path taken on the map, also while the
iPhone is locked, and Stop saves it as a journey on the iPhone or removes it. Settings chooses the
unit and the map: Apple's, built-in outlines made from
[Natural Earth](https://www.naturalearthdata.com) data, which is in the public domain, or
OpenStreetMap for countries downloaded once and used offline. The OpenStreetMap data is
© OpenStreetMap contributors, prepared by [Protomaps](https://protomaps.com). The label font is Noto
Sans, under the SIL Open Font License.

## Privacy and support

The app has no account, ads or analytics, sends your location nowhere and keeps the journeys you
save on the iPhone, as its [privacy policy](PRIVACY.md) explains. Questions and problems go to the
[support page](SUPPORT.md).

## Build

Open `SpeedTrack.xcodeproj` in Xcode 16 or later. Every push to main compiles the app, runs its
tests and archives the Release device build on GitHub Actions.

## TestFlight

Xcode Cloud builds, signs and uploads, with no build or signing key on our side. One App Store
Connect key sets the store listing: its texts from `store/listing.json`, and its three URLs, two
categories and age-rating answers from values fixed in the store workflow. By Marc's decision of
2026-12-02 the store job is also to create the store version and, on his explicit command, which a
session writes as a line in `store/submit`, submit it for App Review; he releases an approved
version himself. A commit to `main` that changes `release/testflight` starts a release.
`CLAUDE.md` has the details.
