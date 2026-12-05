import SwiftUI

@main
struct SpeedTrackApp: App {
    @StateObject private var countryMaps = CountryMapStore()

    init() {
        // Airplane mode is gone, by Marc's word of 2026-12-05, and with it the one setting a
        // flight could switch on, which stays on no phone.
        UserDefaults.standard.removeObject(forKey: "airplaneMode")
    }

    var body: some Scene {
        WindowGroup {
            TabView {
                ContentView()
                    .tabItem { Label("Speed", systemImage: "speedometer") }
                SettingsView()
                    .tabItem { Label("Settings", systemImage: "gearshape") }
            }
            .environmentObject(countryMaps)
        }
    }
}
