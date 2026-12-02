import Foundation

/// Supplies the list a host saved earlier, so a car can show stations before the app UI has run.
/// Called on the main actor and must return quickly from local data; the plugin stores nothing itself.
@MainActor
public protocol RadioPlayerRestoreProvider {
    func restore() -> RestoredPlayer?
}

public struct RestoredPlayer: Sendable, Equatable {
    public let sources: [RadioSourceInfo]
    public let currentIndex: Int

    public init(sources: [RadioSourceInfo], currentIndex: Int) {
        self.sources = sources
        self.currentIndex = currentIndex
    }
}
