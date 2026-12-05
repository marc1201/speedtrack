import SwiftUI

/// The second tab: the journeys saved when tracking stopped, newest first. A tap shows one on the
/// map chosen in Settings, and deleting one asks first.
struct JourneysView: View {
    @EnvironmentObject private var library: JourneyLibrary
    @AppStorage("speedUnit") private var unit: SpeedUnit = .default(for: .current)
    @Environment(\.locale) private var locale
    @State private var deleting: Journey?

    var body: some View {
        NavigationStack {
            List(library.journeys) { journey in
                NavigationLink {
                    JourneyDetail(journey: journey)
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(journey.startedAt.formatted(date: .abbreviated, time: .shortened))
                        Text(journey.summary(in: unit, locale: locale))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
                .swipeActions {
                    // Not a destructive role, which would take the row away before the question.
                    Button("Delete", systemImage: "trash") { deleting = journey }
                        .tint(.red)
                }
            }
            .overlay {
                if library.isLoaded && library.journeys.isEmpty {
                    ContentUnavailableView(
                        "No journeys yet",
                        systemImage: "map",
                        description: Text("Start tracking under Speed. When you stop, save the journey to keep it here, on this iPhone.")
                    )
                }
            }
            .navigationTitle("Journeys")
            .modifier(DeletionQuestion(journey: $deleting))
        }
        .task { await library.load() }
    }
}

/// One journey on the map, with when it ran, how far it went and how fast.
private struct JourneyDetail: View {
    let journey: Journey
    @AppStorage("speedUnit") private var unit: SpeedUnit = .default(for: .current)
    @Environment(\.locale) private var locale
    @Environment(\.dismiss) private var dismiss
    @State private var deleting: Journey?

    var body: some View {
        VStack(spacing: 16) {
            ChosenMap(location: nil, speed: nil, route: journey.route, area: journey.area)
                .clipShape(RoundedRectangle(cornerRadius: 12))
            Grid(alignment: .leading, horizontalSpacing: 16, verticalSpacing: 8) {
                row("Started", journey.startedAt.formatted(date: .abbreviated, time: .shortened))
                row("Stopped", journey.endedAt.formatted(date: .abbreviated, time: .shortened))
                row("Distance", unit.distanceLabel(meters: journey.distance, locale: locale))
                if let topSpeed = journey.topSpeed {
                    row("Top speed", unit.rateLabel(metersPerSecond: topSpeed))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        }
        .padding()
        .navigationTitle(journey.startedAt.formatted(date: .abbreviated, time: .omitted))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            Button("Delete", systemImage: "trash") { deleting = journey }
        }
        .modifier(DeletionQuestion(journey: $deleting, deleted: { dismiss() }))
    }

    private func row(_ title: String, _ value: String) -> some View {
        GridRow {
            Text(title)
                .foregroundStyle(.secondary)
            Text(value)
                .monospacedDigit()
        }
    }
}

/// Asks before a journey is deleted, since nothing can bring it back.
private struct DeletionQuestion: ViewModifier {
    @Binding var journey: Journey?
    var deleted: () -> Void = {}
    @EnvironmentObject private var library: JourneyLibrary

    func body(content: Content) -> some View {
        content.confirmationDialog(
            "Delete this journey?",
            isPresented: Binding(get: { journey != nil }, set: { if !$0 { journey = nil } }),
            titleVisibility: .visible,
            presenting: journey
        ) { journey in
            Button("Delete", role: .destructive) {
                library.delete(journey)
                deleted()
            }
        } message: { _ in
            Text("It is removed from this iPhone and cannot be brought back.")
        }
    }
}
