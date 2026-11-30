import Foundation

let maxReconnectBudget: TimeInterval = 9 * 60

struct ReconnectScheduler {
    private let clock: () -> TimeInterval
    private let initialDelay: TimeInterval
    private let maxDelay: TimeInterval
    private let stableAfter: TimeInterval
    private var lostAt: TimeInterval?
    private var connectedAt: TimeInterval?
    private var attempts = 0

    init(
        clock: @escaping () -> TimeInterval,
        initialDelay: TimeInterval = 1,
        maxDelay: TimeInterval = 30,
        stableAfter: TimeInterval = 3
    ) {
        self.clock = clock
        self.initialDelay = initialDelay
        self.maxDelay = maxDelay
        self.stableAfter = stableAfter
    }

    mutating func nextDelay(giveUpAfter: TimeInterval) -> TimeInterval? {
        let now = clock()
        let lost = lostAt ?? now
        lostAt = lost
        connectedAt = nil
        let remaining = min(giveUpAfter, maxReconnectBudget) - (now - lost)
        guard remaining > 0 else { return nil }
        defer { attempts += 1 }
        return min(backoff(attempt: attempts), remaining)
    }

    @discardableResult
    mutating func connected() -> Bool {
        guard lostAt != nil, connectedAt == nil else { return false }
        connectedAt = clock()
        return true
    }

    var hasConnected: Bool { connectedAt != nil }

    var isStable: Bool {
        guard let connectedAt else { return false }
        return clock() - connectedAt >= stableAfter
    }

    var remainingUntilStable: TimeInterval? {
        connectedAt.map { max(0, stableAfter - (clock() - $0)) }
    }

    mutating func reset() {
        lostAt = nil
        connectedAt = nil
        attempts = 0
    }

    private func backoff(attempt: Int) -> TimeInterval {
        guard attempt < 16 else { return maxDelay }
        return min(initialDelay * Double(1 << attempt), maxDelay)
    }
}
