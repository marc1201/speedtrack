import Foundation

/// The saved journeys for the screen. It reads them when the Journeys tab first shows, not at
/// launch, so that their files, which stay locked while the phone is, are read once it is open.
@MainActor
final class JourneyLibrary: ObservableObject {
    @Published private(set) var journeys: [Journey] = []
    /// False until the files have been read, so that the list does not say "none" too early.
    @Published private(set) var isLoaded = false

    private let store = JourneyStore(
        directory: URL.applicationSupportDirectory.appending(path: "Journeys", directoryHint: .isDirectory)
    )
    private var isLoading = false

    func load() async {
        guard !isLoaded, !isLoading else { return }
        isLoading = true
        let store = store
        let found = await Task.detached(priority: .userInitiated) { store.load() }.value
        // A journey saved while the files were read stays, whether or not they included it.
        let foundIDs = Set(found.map(\.id))
        journeys = (journeys.filter { !foundIDs.contains($0.id) } + found).sorted { $0.startedAt > $1.startedAt }
        isLoaded = true
        isLoading = false
    }

    func save(_ journey: Journey) throws {
        try store.save(journey)
        journeys.insert(journey, at: 0)
    }

    /// Leaves the journey in the list if its file could not be removed.
    func delete(_ journey: Journey) {
        guard (try? store.delete(journey)) != nil else { return }
        journeys.removeAll { $0.id == journey.id }
    }
}
