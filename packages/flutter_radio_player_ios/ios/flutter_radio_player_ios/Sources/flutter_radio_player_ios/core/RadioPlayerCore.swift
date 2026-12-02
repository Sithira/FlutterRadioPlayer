import AVFoundation
import Foundation
import MediaPlayer
import UIKit

/// The shared radio player. One per process; every Flutter engine and any host
/// code (a CarPlay scene) use the same instance. Commands apply at once and return
/// the snapshot after the command; observers get that snapshot first.
@MainActor
public final class RadioPlayerCore: NSObject {
    private let stallTimeout: TimeInterval = 15

    private static var shared: RadioPlayerCore?

    /// Posted synchronously on the main thread when the shared player is created;
    /// `object` is the new `RadioPlayerCore`.
    public static let didCreateNotification = Notification.Name("RadioPlayerCoreDidCreate")

    /// The shared player, created on first use.
    public static func acquire() -> RadioPlayerCore {
        if let shared { return shared }
        let core = RadioPlayerCore()
        shared = core
        NotificationCenter.default.post(name: didCreateNotification, object: core)
        return core
    }

    /// The shared player if one exists; never creates it.
    public static var existing: RadioPlayerCore? { shared }

    private static var restoreProvider: (any RadioPlayerRestoreProvider)?
    private static var restoreAsked = false
    private static var assetPathResolver: (@MainActor (String) -> String?)?

    /// Registers the host's source of a saved list; call it before a car scene can connect.
    public static func setRestoreProvider(_ provider: (any RadioPlayerRestoreProvider)?) {
        restoreProvider = provider
        restoreAsked = false
    }

    /// Maps a non-http(s) artwork string (a Flutter asset key) to a file path, so the core can load it without Flutter.
    public static func setAssetPathResolver(_ resolver: (@MainActor (String) -> String?)?) {
        assetPathResolver = resolver
    }

    private var player = AVPlayer()
    private var sources: [RadioSourceInfo] = []
    private var currentIndex: Int?
    private var playIntent = false
    private var interrupted = false
    private var pendingRouteLoss = false
    private var routeLossWork: DispatchWorkItem?
    private var nowPlayingTitle: String?
    private var error: RadioPlayerError?
    private var options = RadioPlayerOptionsInfo()
    private var sourcesLoggedForDroppedHeaders: Set<String> = []

    private var item: AVPlayerItem?
    private var itemEnded = false
    private var itemStatusObservation: NSKeyValueObservation?
    private var itemNotificationTokens: [NSObjectProtocol] = []
    private var playerObservations: [NSKeyValueObservation] = []

    private var scheduler = ReconnectScheduler(clock: { ProcessInfo.processInfo.systemUptime })
    private var pauseClock = PauseClock(clock: { ProcessInfo.processInfo.systemUptime })
    private var finiteProbe: StreamProbe?
    private var probedFinite: Bool?
    private var reconnecting = false
    private var reloadWork: DispatchWorkItem?
    private var stableWork: DispatchWorkItem?
    private var stallWork: DispatchWorkItem?
    private var loggedHTTPStatus: Int?
    private var endProbe: StreamProbe?
    private var metadataOutput: AVPlayerItemMetadataOutput?
    private lazy var metadataForwarder = MetadataForwarder(core: self)
    private var sessionActive = false
    private var remoteCommandsRegistered = false
    private let nowPlaying = NowPlayingPublisher()
    private var nowPlayingActive = false

    private var observers: [UUID: @MainActor (RadioPlayerSnapshot) -> Void] = [:]
    private var lastSnapshot = RadioPlayerSnapshot.idle

    private override init() {
        super.init()
        player.volume = 1
        observePlayer()
        let center = NotificationCenter.default
        center.addObserver(self, selector: #selector(interruption(_:)), name: AVAudioSession.interruptionNotification, object: nil)
        center.addObserver(self, selector: #selector(routeChange(_:)), name: AVAudioSession.routeChangeNotification, object: nil)
        center.addObserver(
            self, selector: #selector(mediaServicesReset(_:)),
            name: AVAudioSession.mediaServicesWereResetNotification, object: nil
        )
    }

    // MARK: Public API

    public var snapshot: RadioPlayerSnapshot { makeSnapshot() }

    /// Calls `handler` with every distinct snapshot until the observation is released.
    public func observe(_ handler: @escaping @MainActor (RadioPlayerSnapshot) -> Void) -> RadioPlayerObservation {
        let id = UUID()
        observers[id] = handler
        return RadioPlayerObservation { [weak self] in self?.observers[id] = nil }
    }

    @discardableResult
    public func setSources(_ newSources: [RadioSourceInfo], initialIndex: Int? = nil, autoPlay: Bool = false) throws -> RadioPlayerSnapshot {
        if let initialIndex, !newSources.indices.contains(initialIndex) {
            throw RadioPlayerIndexError(message: "initialIndex \(initialIndex) is out of range for \(newSources.count) sources")
        }
        let selection = selectSource(
            old: sources, oldIndex: currentIndex, new: newSources, initialIndex: initialIndex,
            id: { $0.id }, sameStream: { $0.sameStream(as: $1) }
        )
        sources = newSources.map(resolvingArtwork)
        currentIndex = selection.index
        if selection.index == nil {
            turnOff()
        } else if !selection.keepStream {
            closeStream()
            playIntent = false
            nowPlayingActive = false
        }
        if autoPlay && !sources.isEmpty { startPlayback() }
        return commit()
    }

    /// When the player has no sources, asks the restore provider once for a saved list and loads it without playing.
    @discardableResult
    public func restoreIfNeeded() -> RadioPlayerSnapshot {
        guard sources.isEmpty, !Self.restoreAsked else { return snapshot }
        Self.restoreAsked = true
        guard let restored = Self.restoreProvider?.restore(), !restored.sources.isEmpty else { return snapshot }
        let index = restored.sources.indices.contains(restored.currentIndex) ? restored.currentIndex : 0
        guard let restoredSnapshot = try? setSources(restored.sources, initialIndex: index, autoPlay: false) else { return snapshot }
        registerRemoteCommands()
        return restoredSnapshot
    }

    @discardableResult
    public func setOptions(_ options: RadioPlayerOptionsInfo) -> RadioPlayerSnapshot {
        let policyChanged = self.options.longFormAudio != options.longFormAudio
        self.options = options
        if policyChanged && sessionActive { configureSession() }
        updateRemoteCommands()
        return commit()
    }

    @discardableResult
    public func play(at index: Int? = nil) throws -> RadioPlayerSnapshot {
        guard !sources.isEmpty else { return commit() }
        if let index {
            guard sources.indices.contains(index) else {
                throw RadioPlayerIndexError(message: "Index \(index) is out of range for \(sources.count) sources")
            }
            if index != currentIndex { switchSource(to: index) }
        }
        startPlayback()
        return commit()
    }

    @discardableResult
    public func pause() -> RadioPlayerSnapshot {
        guard !sources.isEmpty else { return commit() }
        playIntent = false
        cancelReconnect()
        player.pause()
        startPauseClock()
        return commit()
    }

    @discardableResult
    public func playOrPause() -> RadioPlayerSnapshot {
        guard !sources.isEmpty else { return commit() }
        if makeSnapshot().status == .playing || makeSnapshot().status == .loading {
            return pause()
        }
        startPlayback()
        return commit()
    }

    @discardableResult
    public func stop() -> RadioPlayerSnapshot {
        guard !sources.isEmpty else { return commit() }
        turnOff()
        return commit()
    }

    @discardableResult
    public func next() -> RadioPlayerSnapshot { step(1) }

    @discardableResult
    public func previous() -> RadioPlayerSnapshot { step(-1) }

    @discardableResult
    public func setVolume(_ volume: Float) -> RadioPlayerSnapshot {
        player.volume = min(max(volume, 0), 1)
        return commit()
    }

    // MARK: Playback

    private var currentSource: RadioSourceInfo? {
        guard let currentIndex, sources.indices.contains(currentIndex) else { return nil }
        return sources[currentIndex]
    }

    private func resolvingArtwork(_ source: RadioSourceInfo) -> RadioSourceInfo {
        var source = source
        source.artworkFilePath = nil
        guard let artwork = source.artwork, !artwork.isEmpty,
              !artwork.hasPrefix("http://"), !artwork.hasPrefix("https://") else { return source }
        source.artworkFilePath = Self.assetPathResolver?(artwork)
        return source
    }

    private func step(_ delta: Int) -> RadioPlayerSnapshot {
        let count = sources.count
        guard count >= 2, let currentIndex else { return commit() }
        var target = currentIndex + delta
        if !(0..<count).contains(target) {
            guard options.wrapAround else { return commit() }
            target = (target + count) % count
        }
        let status = makeSnapshot().status
        let wasPlaying = status == .playing || status == .loading
        switchSource(to: target)
        if wasPlaying { startPlayback() } else { playIntent = false }
        return commit()
    }

    private func switchSource(to index: Int) {
        closeStream()
        currentIndex = index
    }

    private func startPlayback() {
        guard let source = currentSource else { return }
        if reconnecting {
            playIntent = true
            interrupted = false
            return
        }
        playIntent = true
        nowPlayingActive = true
        interrupted = false
        error = nil
        scheduler.reset()
        activateSession()
        reloadIfStale()
        if item == nil || item?.status == .failed || itemEnded {
            guard let url = playableURL(source.url) else {
                closeStream()
                error = RadioPlayerError(code: .invalidSource, message: "Invalid source URL: \(source.url)")
                playIntent = false
                return
            }
            closeStream()
            loadItem(url: url, source: source)
        }
        player.play()
    }

    private func startPauseClock() {
        guard item != nil, !pauseClock.isPaused else { return }
        pauseClock.paused()
        probeFiniteness()
    }

    private func probeFiniteness() {
        guard let item, !item.duration.isNumeric, !hasMetadataTrack(item),
              let source = currentSource, let url = playableURL(source.url) else { return }
        let headers = probeHeaders(source.headers, allowUnsupported: options.allowUnsupportedHeaders)
        finiteProbe = StreamProbe(url: url, headers: headers) { [weak self] finite in
            DispatchQueue.main.async {
                MainActor.assumeIsolated {
                    guard let self, item === self.item else { return }
                    self.finiteProbe = nil
                    self.probedFinite = finite
                }
            }
        }
    }

    private func hasMetadataTrack(_ item: AVPlayerItem) -> Bool {
        item.tracks.contains { $0.assetTrack?.mediaType == .metadata }
    }

    private func reloadIfStale() {
        defer { pauseClock.resumed() }
        guard let item, pauseClock.isStale else { return }
        let live = isLiveSource(duration: item.duration, hasMetadataTrack: hasMetadataTrack(item), probedFinite: probedFinite)
        guard reloadsOnResume(stale: pauseClock.isStale, live: live) else { return }
        nowPlayingTitle = nil
        reloadCurrentItem()
    }

    /// Closes the current item and creates a new one for the current source. The play
    /// intent, the ICY title and a pending reconnect error are kept.
    func reloadCurrentItem() {
        guard let source = currentSource, let url = playableURL(source.url) else { return }
        discardItem()
        loadItem(url: url, source: source)
        if playIntent { player.play() }
    }

    private func loadItem(url: URL, source: RadioSourceInfo) {
        logDroppedHeaders(of: source)
        let asset = AVURLAsset(
            url: url,
            options: assetOptions(url: url, headers: source.headers, allowUnsupported: options.allowUnsupportedHeaders)
        )
        let item = AVPlayerItem(asset: asset)
        let output = AVPlayerItemMetadataOutput(identifiers: titleMetadataIdentifiers.map(\.rawValue))
        output.setDelegate(metadataForwarder, queue: .main)
        item.add(output)
        metadataOutput = output
        itemStatusObservation = item.observe(\.status) { [weak self] item, _ in
            DispatchQueue.main.async { MainActor.assumeIsolated { self?.itemStatusChanged(item) } }
        }
        observeNotifications(of: item)
        itemEnded = false
        loggedHTTPStatus = nil
        self.item = item
        probedFinite = nil
        pauseClock.resumed()
        player.replaceCurrentItem(with: item)
    }

    private func observeNotifications(of item: AVPlayerItem) {
        let center = NotificationCenter.default
        itemNotificationTokens = [
            center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: nil) { [weak self] notification in
                guard let item = notification.object as? AVPlayerItem else { return }
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.itemPlayedToEnd(item) } }
            },
            center.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: item, queue: nil) { [weak self] notification in
                guard let item = notification.object as? AVPlayerItem else { return }
                let underlying = notification.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.itemFailedToPlayToEnd(item, underlying: underlying) } }
            },
            center.addObserver(forName: .AVPlayerItemPlaybackStalled, object: item, queue: nil) { [weak self] notification in
                guard let item = notification.object as? AVPlayerItem else { return }
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.itemStalled(item) } }
            },
            center.addObserver(forName: .AVPlayerItemNewErrorLogEntry, object: item, queue: nil) { [weak self] notification in
                guard let item = notification.object as? AVPlayerItem else { return }
                let status = item.errorLog()?.events.last(where: { $0.errorStatusCode != 0 })?.errorStatusCode
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.itemLoggedError(item, httpStatus: status) } }
            },
        ]
    }

    private func logDroppedHeaders(of source: RadioSourceInfo) {
        #if DEBUG
        let dropped = unsentHeaderNames(source.headers, allowUnsupported: options.allowUnsupportedHeaders)
        guard !dropped.isEmpty, sourcesLoggedForDroppedHeaders.insert(source.id).inserted else { return }
        NSLog("RadioPlayer: headers not sent for source %@ (IosOptions.allowUnsupportedHeaders is off): %@", source.id, dropped.joined(separator: ", "))
        #endif
    }

    private func discardItem() {
        itemStatusObservation?.invalidate()
        itemStatusObservation = nil
        itemNotificationTokens.forEach(NotificationCenter.default.removeObserver)
        itemNotificationTokens = []
        stallWork?.cancel()
        stallWork = nil
        endProbe?.cancel()
        endProbe = nil
        finiteProbe?.cancel()
        finiteProbe = nil
        probedFinite = nil
        pauseClock.resumed()
        metadataOutput = nil
        item = nil
        itemEnded = false
        player.pause()
        player.replaceCurrentItem(with: nil)
    }

    private func closeStream() {
        cancelReconnect()
        discardItem()
        nowPlayingTitle = nil
    }

    private func turnOff() {
        playIntent = false
        nowPlayingActive = false
        closeStream()
        deactivateSession()
    }

    private func cancelReconnect() {
        reconnecting = false
        reloadWork?.cancel()
        reloadWork = nil
        stableWork?.cancel()
        stableWork = nil
        scheduler.reset()
        error = nil
    }

    private func observePlayer() {
        playerObservations = [
            player.observe(\.timeControlStatus) { [weak self] _, _ in
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.timeControlChanged() } }
            },
            player.observe(\.reasonForWaitingToPlay) { [weak self] _, _ in
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.timeControlChanged() } }
            },
            player.observe(\.status) { [weak self] observed, _ in
                guard observed.status == .failed else { return }
                DispatchQueue.main.async { MainActor.assumeIsolated { self?.playerFailed(observed) } }
            },
        ]
    }

    private func playerFailed(_ failed: AVPlayer) {
        guard failed === player else { return }
        rebuildPlayer()
        guard playIntent else {
            commit()
            return
        }
        lose(RadioPlayerError(code: .unknown, message: "The audio player failed"), retryable: true)
    }

    private func rebuildPlayer() {
        let volume = player.volume
        playerObservations.forEach { $0.invalidate() }
        playerObservations = []
        discardItem()
        player = AVPlayer()
        player.volume = volume
        observePlayer()
    }

    private func itemStatusChanged(_ changed: AVPlayerItem) {
        guard changed === item else { return }
        switch changed.status {
        case .failed:
            lose(changed.error)
        case .readyToPlay:
            reconnectProgress()
            commit()
        default:
            break
        }
    }

    private func itemFailedToPlayToEnd(_ failed: AVPlayerItem, underlying: Error?) {
        guard failed === item else { return }
        lose(underlying ?? failed.error)
    }

    private func itemPlayedToEnd(_ ended: AVPlayerItem) {
        guard ended === item else { return }
        let hasMetadataTrack = ended.tracks.contains { $0.assetTrack?.mediaType == .metadata }
        switch streamEnd(duration: ended.duration, hasMetadataTrack: hasMetadataTrack) {
        case .stop:
            stopAtEnd()
        case .reconnect:
            streamEnded()
        case .probe:
            probeStreamLength(of: ended)
        }
    }

    private func stopAtEnd() {
        itemEnded = true
        playIntent = false
        player.pause()
        commit()
    }

    private func streamEnded() {
        lose(RadioPlayerError(code: .network, message: "The stream ended"), retryable: true)
    }

    private func probeStreamLength(of ended: AVPlayerItem) {
        guard let source = currentSource, let url = playableURL(source.url) else { return streamEnded() }
        let headers = probeHeaders(source.headers, allowUnsupported: options.allowUnsupportedHeaders)
        endProbe = StreamProbe(url: url, headers: headers) { [weak self] finite in
            DispatchQueue.main.async {
                MainActor.assumeIsolated {
                    guard let self, ended === self.item else { return }
                    self.endProbe = nil
                    if finite { self.stopAtEnd() } else { self.streamEnded() }
                }
            }
        }
    }

    private func itemStalled(_ stalled: AVPlayerItem) {
        guard stalled === item else { return }
        evaluateStall()
    }

    private func itemLoggedError(_ logged: AVPlayerItem, httpStatus: Int?) {
        guard logged === item, let httpStatus else { return }
        loggedHTTPStatus = httpStatus
    }

    private var isStalled: Bool {
        playIntent && !interrupted && item?.status == .readyToPlay
            && player.timeControlStatus == .waitingToPlayAtSpecifiedRate
    }

    private func evaluateStall() {
        guard isStalled else {
            stallWork?.cancel()
            stallWork = nil
            return
        }
        guard stallWork == nil else { return }
        let work = DispatchWorkItem { [weak self] in
            MainActor.assumeIsolated { self?.stallTimedOut() }
        }
        stallWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + stallTimeout, execute: work)
    }

    private func stallTimedOut() {
        stallWork = nil
        guard isStalled else { return }
        if let status = loggedHTTPStatus {
            let classification = failureClassification(httpStatus: status)
            lose(RadioPlayerError(code: .httpStatus, message: "HTTP \(status) while the stream was stalled"), retryable: classification.retryable)
        } else {
            lose(RadioPlayerError(code: .timeout, message: "Playback stalled"), retryable: true)
        }
    }

    private func lose(_ error: Error?) {
        let classification = failureClassification(of: error)
        let description = (error as NSError?)?.localizedDescription ?? ""
        let failure = RadioPlayerError(code: classification.code, message: description.isEmpty ? "Playback failed" : description)
        lose(failure, retryable: classification.retryable)
    }

    private func lose(_ failure: RadioPlayerError, retryable: Bool) {
        stallWork?.cancel()
        stallWork = nil
        guard playIntent, !interrupted else {
            discardItem()
            commit()
            return
        }
        guard retryable, reloadWork == nil else {
            if !retryable { giveUp(with: failure) }
            return
        }
        guard let delay = scheduler.nextDelay(giveUpAfter: options.reconnectGiveUpAfter) else {
            giveUp(with: failure)
            return
        }
        stableWork?.cancel()
        stableWork = nil
        discardItem()
        reconnecting = true
        error = failure
        let work = DispatchWorkItem { [weak self] in
            MainActor.assumeIsolated { self?.reconnectNow() }
        }
        reloadWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
        commit()
    }

    private func giveUp(with failure: RadioPlayerError) {
        reloadWork?.cancel()
        reloadWork = nil
        stableWork?.cancel()
        stableWork = nil
        scheduler.reset()
        reconnecting = false
        playIntent = false
        discardItem()
        nowPlayingTitle = nil
        error = failure
        commit()
    }

    private func reconnectNow() {
        reloadWork = nil
        guard reconnecting else { return }
        reloadCurrentItem()
        commit()
    }

    private func reconnectProgress() {
        guard reconnecting, isRendering, stableWork == nil else { return }
        scheduler.connected()
        let work = DispatchWorkItem { [weak self] in
            MainActor.assumeIsolated { self?.reconnectStabilityCheck() }
        }
        stableWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + (scheduler.remainingUntilStable ?? 0), execute: work)
    }

    private func reconnectStabilityCheck() {
        stableWork = nil
        guard reconnecting else { return }
        guard isRendering, scheduler.isStable else { return reconnectProgress() }
        reconnecting = false
        error = nil
        scheduler.reset()
        commit()
    }

    private var isRendering: Bool {
        item?.status == .readyToPlay && player.timeControlStatus == .playing
    }

    private func timeControlChanged() {
        if routeLossClearsIntent(pendingRouteLoss: pendingRouteLoss, playerPaused: player.timeControlStatus == .paused) {
            clearIntentAfterRouteLoss()
        }
        evaluateStall()
        reconnectProgress()
        commit()
    }

    @objc private nonisolated func interruption(_ notification: Notification) {
        guard let info = notification.userInfo,
              let raw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
        let optionsRaw = info[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
        let reasonRaw = info[AVAudioSessionInterruptionReasonKey] as? UInt
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                switch type {
                case .began:
                    let appWasSuspendedIsReal: Bool
                    if #available(iOS 16, *) { appWasSuspendedIsReal = true } else { appWasSuspendedIsReal = false }
                    guard interruptionBeginsPlayback(
                        playIntent: self.playIntent, reasonRaw: reasonRaw, appWasSuspendedIsReal: appWasSuspendedIsReal
                    ) else { return }
                    self.interrupted = true
                    self.player.pause()
                    self.startPauseClock()
                case .ended:
                    let shouldResume = AVAudioSession.InterruptionOptions(rawValue: optionsRaw).contains(.shouldResume)
                    let resume = resumesAfterInterruption(
                        interrupted: self.interrupted, playIntent: self.playIntent, shouldResume: shouldResume
                    )
                    if self.interrupted && !resume { self.playIntent = false }
                    self.interrupted = false
                    if resume { self.startPlayback() }
                @unknown default:
                    break
                }
                self.commit()
            }
        }
    }

    @objc private nonisolated func routeChange(_ notification: Notification) {
        guard let raw = notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
              let reason = AVAudioSession.RouteChangeReason(rawValue: raw) else { return }
        DispatchQueue.main.async {
            MainActor.assumeIsolated { self.routeChanged(reason: reason) }
        }
    }

    private func routeChanged(reason: AVAudioSession.RouteChangeReason) {
        switch routeLossAction(reason: reason, playerPaused: player.timeControlStatus == .paused) {
        case .ignore:
            break
        case .clearIntentNow:
            clearIntentAfterRouteLoss()
        case .clearIntentWhenPaused:
            pendingRouteLoss = true
            routeLossWork?.cancel()
            let work = DispatchWorkItem { [weak self] in
                MainActor.assumeIsolated {
                    self?.pendingRouteLoss = false
                    self?.routeLossWork = nil
                }
            }
            routeLossWork = work
            DispatchQueue.main.asyncAfter(deadline: .now() + 3, execute: work)
        }
    }

    private func clearIntentAfterRouteLoss() {
        pendingRouteLoss = false
        routeLossWork?.cancel()
        routeLossWork = nil
        guard playIntent else { return }
        playIntent = false
        interrupted = false
        cancelReconnect()
        startPauseClock()
        commit()
    }

    @objc private nonisolated func mediaServicesReset(_ notification: Notification) {
        DispatchQueue.main.async {
            MainActor.assumeIsolated { self.servicesWereReset() }
        }
    }

    private func servicesWereReset() {
        playIntent = false
        interrupted = false
        pendingRouteLoss = false
        routeLossWork?.cancel()
        routeLossWork = nil
        cancelReconnect()
        rebuildPlayer()
        if sessionActive {
            configureSession()
            try? AVAudioSession.sharedInstance().setActive(true)
        }
        commit()
    }

    // MARK: Snapshot

    private func makeSnapshot() -> RadioPlayerSnapshot {
        let facts = PlayerFacts(
            hasSources: !sources.isEmpty,
            reconnectPending: reconnecting,
            failed: error != nil,
            playRequested: playIntent && !interrupted,
            rendering: isRendering
        )
        return RadioPlayerSnapshot(
            status: status(of: facts),
            sources: sources,
            currentIndex: currentIndex,
            nowPlayingTitle: nowPlayingTitle,
            volume: player.volume,
            error: error
        )
    }

    @discardableResult
    private func commit() -> RadioPlayerSnapshot {
        let snapshot = makeSnapshot()
        if snapshot != lastSnapshot {
            lastSnapshot = snapshot
            for observer in observers.values { observer(snapshot) }
        }
        updateRemoteCommands()
        nowPlaying.render(snapshot, active: nowPlayingActive)
        return snapshot
    }

    // MARK: Session, remote commands, now playing

    private func activateSession() {
        if !sessionActive {
            configureSession()
            try? AVAudioSession.sharedInstance().setActive(true)
            sessionActive = true
        }
        registerRemoteCommands()
    }

    private func configureSession() {
        try? AVAudioSession.sharedInstance().setCategory(
            .playback, mode: .default, policy: routeSharingPolicy(longFormAudio: options.longFormAudio)
        )
    }

    private func deactivateSession() {
        guard sessionActive else { return }
        sessionActive = false
        unregisterRemoteCommands()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func registerRemoteCommands() {
        guard !remoteCommandsRegistered else { return updateRemoteCommands() }
        remoteCommandsRegistered = true
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget(self, action: #selector(remotePlay(_:)))
        center.pauseCommand.addTarget(self, action: #selector(remotePause(_:)))
        center.togglePlayPauseCommand.addTarget(self, action: #selector(remoteToggle(_:)))
        center.nextTrackCommand.addTarget(self, action: #selector(remoteNext(_:)))
        center.previousTrackCommand.addTarget(self, action: #selector(remotePrevious(_:)))
        for command in [center.seekForwardCommand, center.seekBackwardCommand, center.skipForwardCommand,
                        center.skipBackwardCommand, center.changePlaybackPositionCommand] {
            command.isEnabled = false
        }
        updateRemoteCommands()
    }

    private func unregisterRemoteCommands() {
        guard remoteCommandsRegistered else { return }
        remoteCommandsRegistered = false
        let center = MPRemoteCommandCenter.shared()
        for command in [center.playCommand, center.pauseCommand, center.togglePlayPauseCommand,
                        center.nextTrackCommand, center.previousTrackCommand] {
            command.removeTarget(self)
        }
    }

    private func updateRemoteCommands() {
        guard remoteCommandsRegistered else { return }
        let center = MPRemoteCommandCenter.shared()
        let canStep = sources.count >= 2
        let index = currentIndex ?? 0
        center.nextTrackCommand.isEnabled = canStep && (options.wrapAround || index < sources.count - 1)
        center.previousTrackCommand.isEnabled = canStep && (options.wrapAround || index > 0)
    }

    @objc private func remotePlay(_ event: MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus {
        restoreIfNeeded()
        _ = try? play()
        return .success
    }

    @objc private func remotePause(_ event: MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus {
        pause()
        return .success
    }

    @objc private func remoteToggle(_ event: MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus {
        playOrPause()
        return .success
    }

    @objc private func remoteNext(_ event: MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus {
        next()
        return .success
    }

    @objc private func remotePrevious(_ event: MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus {
        previous()
        return .success
    }
}

extension RadioPlayerCore {
    fileprivate func receivedStreamTitle(_ title: String, from output: AVPlayerItemMetadataOutput) {
        guard output === metadataOutput, title != nowPlayingTitle else { return }
        nowPlayingTitle = title
        commit()
    }
}

private final class MetadataForwarder: NSObject, AVPlayerItemMetadataOutputPushDelegate {
    private weak var core: RadioPlayerCore?

    @MainActor
    init(core: RadioPlayerCore) {
        self.core = core
    }

    nonisolated func metadataOutput(
        _ output: AVPlayerItemMetadataOutput,
        didOutputTimedMetadataGroups groups: [AVTimedMetadataGroup],
        from track: AVPlayerItemTrack?
    ) {
        let title = groups.lazy.flatMap(\.items).compactMap { streamTitle(identifier: $0.identifier, value: $0.stringValue) }.first
        guard let title else { return }
        MainActor.assumeIsolated { core?.receivedStreamTitle(title, from: output) }
    }
}
