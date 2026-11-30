import CoreMedia
import Foundation

let liveResumeAfter: TimeInterval = 30

struct PauseClock {
    private let clock: () -> TimeInterval
    private let threshold: TimeInterval
    private var pausedAt: TimeInterval?

    init(clock: @escaping () -> TimeInterval, threshold: TimeInterval = liveResumeAfter) {
        self.clock = clock
        self.threshold = threshold
    }

    var isPaused: Bool { pausedAt != nil }

    var isStale: Bool {
        guard let pausedAt else { return false }
        return clock() - pausedAt > threshold
    }

    mutating func paused() {
        if pausedAt == nil { pausedAt = clock() }
    }

    mutating func resumed() {
        pausedAt = nil
    }

    mutating func reloaded() {
        if pausedAt != nil { pausedAt = clock() }
    }
}

func isLiveSource(duration: CMTime, hasMetadataTrack: Bool, probedFinite: Bool?) -> Bool {
    if duration.isNumeric { return false }
    return hasMetadataTrack || probedFinite != true
}

func reloadsOnResume(stale: Bool, live: Bool) -> Bool {
    stale && live
}
