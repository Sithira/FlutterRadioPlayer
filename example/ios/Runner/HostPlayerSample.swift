import flutter_radio_player_ios

@MainActor
final class HostPlayerSample {
    private let core = RadioPlayerCore.acquire()
    private var observation: RadioPlayerObservation?
    private let onStatus: (RadioPlaybackStatus) -> Void

    init(onStatus: @escaping (RadioPlaybackStatus) -> Void) {
        self.onStatus = onStatus
    }

    func start(stations: [RadioSourceInfo]) throws {
        observation = core.observe { [weak self] in self?.onStatus($0.status) }
        try core.setSources(stations, initialIndex: 0)
        try core.play(at: 0)
    }

    func pause() {
        core.pause()
    }

    func nextStation() {
        core.next()
    }

    func stop() {
        observation?.invalidate()
        observation = nil
    }
}
