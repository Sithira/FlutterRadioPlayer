import AVFoundation
import MediaPlayer
import UIKit
import XCTest

@testable import Runner
@testable import flutter_radio_player_ios

private func fixture(_ name: String, section: String = "cases") throws -> [[String: Any]] {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
    let data = try Data(contentsOf: root.appendingPathComponent("test_fixtures/\(name)"))
    let json = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    return try XCTUnwrap(json[section] as? [[String: Any]])
}

private func errorChain(_ entries: [[String: Any]]) -> NSError {
    var error: NSError?
    for entry in entries.reversed() {
        var info: [String: Any] = [:]
        if let description = entry["description"] as? String { info["NSDescription"] = description }
        if let error { info[NSUnderlyingErrorKey] = error }
        error = NSError(domain: entry["domain"] as! String, code: entry["code"] as! Int, userInfo: info)
    }
    return error!
}

private func sources(_ value: Any?) -> [RadioSourceInfo] {
    (value as? [[String: Any]] ?? []).map {
        RadioSourceInfo(
            url: $0["url"] as! String,
            id: $0["id"] as? String,
            title: $0["title"] as? String,
            artwork: $0["artwork"] as? String,
            headers: $0["headers"] as? [String: String] ?? [:]
        )
    }
}

class SharedTablesTests: XCTestCase {
    func testSelectionCases() throws {
        for testCase in try fixture("selection_cases.json") {
            let name = testCase["name"] as! String
            let selection = selectSource(
                old: sources(testCase["old"]),
                oldIndex: testCase["oldIndex"] as? Int,
                new: sources(testCase["new"]),
                initialIndex: testCase["initialIndex"] as? Int,
                id: { $0.id },
                sameStream: { $0.sameStream(as: $1) }
            )
            XCTAssertEqual(selection.index, testCase["expectedIndex"] as? Int, name)
            XCTAssertEqual(selection.keepStream, testCase["expectedStream"] as? String == "keep", name)
        }
    }

    func testURLCases() throws {
        for testCase in try fixture("url_cases.json") {
            let input = testCase["input"] as! String
            XCTAssertEqual(playableURL(input) != nil, testCase["valid"] as! Bool, "\"\(input)\"")
        }
    }

    func testIOSErrorCases() throws {
        for testCase in try fixture("error_cases.json", section: "ios") {
            let name = testCase["name"] as! String
            let classification = failureClassification(of: errorChain(testCase["chain"] as! [[String: Any]]))
            XCTAssertEqual(classification.code.rawValue, testCase["expectedCode"] as? String, name)
            XCTAssertEqual(classification.retryable, testCase["retryable"] as? Bool, name)
            XCTAssertEqual(classification.httpStatus, testCase["expectedStatus"] as? Int, name)
        }
    }

    func testStatusCases() throws {
        for testCase in try fixture("status_cases.json") {
            let inputs = testCase["inputs"] as! [String: Bool]
            let facts = PlayerFacts(
                hasSources: inputs["hasSources"]!,
                reconnectPending: inputs["reconnectPending"]!,
                failed: inputs["failed"]!,
                playRequested: inputs["playRequested"]!,
                rendering: inputs["rendering"]!
            )
            XCTAssertEqual(status(of: facts).rawValue, testCase["expected"] as! String, testCase["name"] as! String)
        }
    }
}

class ReconnectSchedulerTests: XCTestCase {
    private var now: TimeInterval = 0
    private lazy var scheduler = ReconnectScheduler(clock: { [unowned self] in now })

    private func delaysUntilGiveUp(_ giveUpAfter: TimeInterval) -> [TimeInterval] {
        var delays: [TimeInterval] = []
        while let delay = scheduler.nextDelay(giveUpAfter: giveUpAfter) {
            delays.append(delay)
            now += delay
        }
        return delays
    }

    func testBackoffDoublesFromOneSecondAndCapsAtThirty() {
        XCTAssertEqual(Array(delaysUntilGiveUp(600).prefix(7)), [1, 2, 4, 8, 16, 30, 30])
    }

    func testLastDelayIsClampedToWhatRemainsOfTheBudget() {
        XCTAssertEqual(delaysUntilGiveUp(20), [1, 2, 4, 8, 5])
    }

    func testBudgetIsMeasuredFromTheFirstFailure() {
        _ = scheduler.nextDelay(giveUpAfter: 10)
        now += 9.999
        XCTAssertEqual(try XCTUnwrap(scheduler.nextDelay(giveUpAfter: 10)), 0.001, accuracy: 0.0001)
        now += 0.001
        XCTAssertNil(scheduler.nextDelay(giveUpAfter: 10))
    }

    func testBudgetIsCappedAtNineMinutes() {
        XCTAssertEqual(delaysUntilGiveUp(30 * 60).reduce(0, +), maxReconnectBudget, accuracy: 0.0001)
    }

    func testZeroBudgetGivesUpAtOnce() {
        XCTAssertNil(scheduler.nextDelay(giveUpAfter: 0))
    }

    func testStaysExhaustedUntilReset() {
        _ = delaysUntilGiveUp(5)
        XCTAssertNil(scheduler.nextDelay(giveUpAfter: 5))
        scheduler.reset()
        XCTAssertEqual(scheduler.nextDelay(giveUpAfter: 5), 1)
    }

    func testResetRestartsTheBackoff() {
        _ = scheduler.nextDelay(giveUpAfter: 60)
        _ = scheduler.nextDelay(giveUpAfter: 60)
        scheduler.reset()
        XCTAssertEqual(scheduler.nextDelay(giveUpAfter: 60), 1)
    }

    func testConnectionIsStableOnlyAfterTheStableWindowWithoutAnotherFailure() {
        _ = scheduler.nextDelay(giveUpAfter: 60)
        scheduler.connected()
        XCTAssertTrue(scheduler.hasConnected)
        now += 2.999
        XCTAssertFalse(scheduler.isStable)
        now += 0.001
        XCTAssertTrue(scheduler.isStable)
        _ = scheduler.nextDelay(giveUpAfter: 60)
        XCTAssertFalse(scheduler.hasConnected)
        XCTAssertFalse(scheduler.isStable)
    }

    func testConnectionWithoutALossIsIgnored() {
        XCTAssertFalse(scheduler.connected())
        XCTAssertFalse(scheduler.hasConnected)
    }
}

class PauseClockTests: XCTestCase {
    private var now: TimeInterval = 1_000
    private lazy var clock = PauseClock(clock: { [unowned self] in now })

    func testThresholdIsThirtySeconds() {
        XCTAssertEqual(liveResumeAfter, 30)
    }

    func testNeverPausedIsNeverStale() {
        now += 600
        XCTAssertFalse(clock.isPaused)
        XCTAssertFalse(clock.isStale)
    }

    func testExactlyThirtySecondsIsNotStaleAndAMillisecondMoreIs() {
        clock.paused()
        now += 30
        XCTAssertFalse(clock.isStale)
        now += 0.001
        XCTAssertTrue(clock.isStale)
    }

    func testASecondPauseCauseKeepsTheEarliestStart() {
        clock.paused()
        now += 20
        clock.paused()
        now += 11
        XCTAssertTrue(clock.isStale)
    }

    func testResumingClearsThePause() {
        clock.paused()
        now += 60
        clock.resumed()
        XCTAssertFalse(clock.isPaused)
        XCTAssertFalse(clock.isStale)
    }

    func testAFreshLoadWhilePausedRestartsTheClock() {
        clock.paused()
        now += 40
        clock.reloaded()
        XCTAssertTrue(clock.isPaused)
        XCTAssertFalse(clock.isStale)
        now += 31
        XCTAssertTrue(clock.isStale)
    }

    func testAFreshLoadWhilePlayingDoesNotStartAPause() {
        clock.reloaded()
        XCTAssertFalse(clock.isPaused)
    }

    func testTheClockRunsAgainAfterAResume() {
        clock.paused()
        now += 40
        clock.resumed()
        clock.paused()
        now += 5
        XCTAssertFalse(clock.isStale)
    }
}

class LiveResumeDecisionTests: XCTestCase {
    private let finite = CMTime(seconds: 3, preferredTimescale: 600)

    func testEndedHlsPlaylistIsFinite() {
        XCTAssertFalse(isLiveSource(duration: finite, hasMetadataTrack: false, probedFinite: nil))
        XCTAssertFalse(isLiveSource(duration: finite, hasMetadataTrack: true, probedFinite: false))
    }

    func testIcyMetadataMakesAProgressiveStreamLive() {
        XCTAssertTrue(isLiveSource(duration: .indefinite, hasMetadataTrack: true, probedFinite: nil))
    }

    func testProgressiveWithoutMetadataFollowsTheProbe() {
        XCTAssertFalse(isLiveSource(duration: .indefinite, hasMetadataTrack: false, probedFinite: true))
        XCTAssertTrue(isLiveSource(duration: .indefinite, hasMetadataTrack: false, probedFinite: false))
        XCTAssertTrue(isLiveSource(duration: .indefinite, hasMetadataTrack: false, probedFinite: nil))
    }

    func testOnlyAStaleLiveSourceReloads() {
        XCTAssertTrue(reloadsOnResume(stale: true, live: true))
        XCTAssertFalse(reloadsOnResume(stale: true, live: false))
        XCTAssertFalse(reloadsOnResume(stale: false, live: true))
    }
}

class StreamEndTests: XCTestCase {
    private let finite = CMTime(seconds: 3, preferredTimescale: 600)

    func testNumericDurationStopsAtItsEnd() {
        XCTAssertEqual(streamEnd(duration: finite, hasMetadataTrack: false), .stop)
        XCTAssertEqual(streamEnd(duration: finite, hasMetadataTrack: true), .stop)
    }

    func testIndefiniteDurationWithIcyMetadataIsLive() {
        XCTAssertEqual(streamEnd(duration: .indefinite, hasMetadataTrack: true), .reconnect)
        XCTAssertEqual(streamEnd(duration: .invalid, hasMetadataTrack: true), .reconnect)
        XCTAssertEqual(streamEnd(duration: .positiveInfinity, hasMetadataTrack: true), .reconnect)
    }

    func testIndefiniteDurationWithoutMetadataAsksTheServer() {
        XCTAssertEqual(streamEnd(duration: .indefinite, hasMetadataTrack: false), .probe)
    }

    private func response(status: Int = 200, length: Int?, type: String = "audio/mpeg", headers: [String: String] = [:]) -> HTTPURLResponse {
        var fields = headers
        fields["Content-Type"] = type
        if let length { fields["Content-Length"] = String(length) }
        return HTTPURLResponse(url: URL(string: "http://radio.example/s")!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: fields)!
    }

    func testResponseWithLengthAndNoIcyHeadersIsFinite() {
        XCTAssertTrue(isFiniteResponse(response(length: 48_000)))
    }

    func testResponseWithoutLengthIsLive() {
        XCTAssertFalse(isFiniteResponse(response(length: nil)))
    }

    func testIcyHeadersMakeAResponseLiveEvenWithALength() {
        XCTAssertFalse(isFiniteResponse(response(length: 48_000, headers: ["icy-name": "Radio"])))
    }

    func testPlaylistsAndErrorsAreNotFinite() {
        XCTAssertFalse(isFiniteResponse(response(length: 300, type: "application/vnd.apple.mpegurl")))
        XCTAssertFalse(isFiniteResponse(response(status: 503, length: 0)))
    }

    func testProbeSendsOnlyDocumentedHeadersUnlessOptedIn() {
        let headers = ["User-Agent": "A", "cookie": "s=1", "X-Token": "t"]
        XCTAssertEqual(Set(probeHeaders(headers, allowUnsupported: false).keys), ["User-Agent", "cookie"])
        XCTAssertEqual(probeHeaders(headers, allowUnsupported: true), headers)
    }
}

class MetadataTitleTests: XCTestCase {
    func testStreamTitleIsKeptAndTrimmed() {
        XCTAssertEqual(streamTitle(identifier: .icyMetadataStreamTitle, value: "Artist - Song"), "Artist - Song")
        XCTAssertEqual(streamTitle(identifier: .icyMetadataStreamTitle, value: "  Song \n"), "Song")
    }

    func testOtherIdentifiersAreRejected() {
        let junk = "&artist=Add&title=A1&album=B"
        XCTAssertNil(streamTitle(identifier: .icyMetadataStreamURL, value: junk))
        XCTAssertNil(streamTitle(identifier: .id3MetadataTitleDescription, value: "Song"))
        XCTAssertNil(streamTitle(identifier: .id3MetadataLeadPerformer, value: "Artist"))
        XCTAssertNil(streamTitle(identifier: nil, value: "Song"))
    }

    func testEmptyAndWhitespaceAreRejected() {
        XCTAssertNil(streamTitle(identifier: .icyMetadataStreamTitle, value: ""))
        XCTAssertNil(streamTitle(identifier: .icyMetadataStreamTitle, value: " \t\n"))
        XCTAssertNil(streamTitle(identifier: .icyMetadataStreamTitle, value: nil))
    }
}

@MainActor
class RadioPlayerCoreTests: XCTestCase {
    func testTwoObservationsReceiveEverySnapshotInOrder() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources([])
        var first: [RadioPlayerSnapshot] = []
        var second: [RadioPlayerSnapshot] = []
        let a = core.observe { first.append($0) }
        let b = core.observe { second.append($0) }

        let list = [
            RadioSourceInfo(url: "https://a.example/s", title: "A"),
            RadioSourceInfo(url: "https://b.example/s", title: "B"),
        ]
        let afterSet = try core.setSources(list, initialIndex: 1)
        let afterVolume = core.setVolume(0.3)
        let afterEmpty = try core.setSources([])

        XCTAssertEqual(first, [afterSet, afterVolume, afterEmpty])
        XCTAssertEqual(second, first)
        XCTAssertEqual(afterSet.status, .paused)
        XCTAssertEqual(afterSet.currentSource, list[1])
        XCTAssertEqual(afterEmpty.status, .idle)
        a.invalidate()
        withExtendedLifetime(b) {}
    }

    func testOutOfRangeIndexThrowsAndChangesNothing() throws {
        let core = RadioPlayerCore.acquire()
        let before = try core.setSources([RadioSourceInfo(url: "https://a.example/s")])
        XCTAssertThrowsError(try core.play(at: 3)) { XCTAssertTrue($0 is RadioPlayerIndexError) }
        XCTAssertThrowsError(try core.setSources([], initialIndex: 0))
        XCTAssertEqual(core.snapshot, before)
        try core.setSources([])
    }

    func testInvalidURLFailsWithoutNetwork() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources([RadioSourceInfo(url: "not a url")])
        let snapshot = try core.play()
        XCTAssertEqual(snapshot.status, .error)
        XCTAssertEqual(snapshot.error?.code, .invalidSource)
        try core.setSources([])
    }

    func testReleasedObservationStopsReceiving() throws {
        let core = RadioPlayerCore.acquire()
        var count = 0
        var observation: RadioPlayerObservation? = core.observe { _ in count += 1 }
        try core.setSources([RadioSourceInfo(url: "https://a.example/s")])
        XCTAssertEqual(count, 1)
        observation = nil
        try core.setSources([])
        XCTAssertEqual(count, 1)
        XCTAssertNil(observation)
    }

    func testSetSourcesPublishesNothingBeforePlay() throws {
        let core = RadioPlayerCore.acquire()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        try core.setSources([RadioSourceInfo(url: "https://a.example/s", title: "A")])
        XCTAssertNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
        try core.play()
        XCTAssertEqual(MPNowPlayingInfoCenter.default().nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "A")
        core.stop()
        XCTAssertNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
        try core.setSources([])
    }

    func testRemoteCommandsFollowListAndWrapAround() throws {
        let core = RadioPlayerCore.acquire()
        let center = MPRemoteCommandCenter.shared()
        let list = (0..<3).map { RadioSourceInfo(url: "https://s\($0).example/s") }
        try core.setSources(list, initialIndex: 2)
        try core.play()
        XCTAssertTrue(center.nextTrackCommand.isEnabled)
        XCTAssertFalse(center.changePlaybackPositionCommand.isEnabled)
        core.setOptions(RadioPlayerOptionsInfo(wrapAround: false))
        XCTAssertFalse(center.nextTrackCommand.isEnabled)
        XCTAssertTrue(center.previousTrackCommand.isEnabled)
        core.setOptions(RadioPlayerOptionsInfo())
        try core.setSources([list[0]])
        try core.play()
        XCTAssertFalse(center.nextTrackCommand.isEnabled)
        XCTAssertFalse(center.previousTrackCommand.isEnabled)
        try core.setSources([])
    }

    func testPlayOrPauseUsesPlayIntentAndNextKeepsIt() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources((0..<2).map { RadioSourceInfo(url: "https://s\($0).example/s") })
        XCTAssertEqual(core.playOrPause().status, .loading)
        XCTAssertEqual(core.next().status, .loading)
        XCTAssertEqual(core.playOrPause().status, .paused)
        XCTAssertEqual(core.next().status, .paused)
        XCTAssertEqual(core.snapshot.currentIndex, 0)
        try core.setSources([])
    }

}

class AssetOptionsTests: XCTestCase {
    private let url = URL(string: "https://radio.example/stream")!
    private let headers = ["User-Agent": "FrpAgent/1.0", "cookie": "sid=1; theme=dark", "X-Token": "secret"]

    func testDocumentedKeysCarryUserAgentAndCookies() throws {
        let options = try XCTUnwrap(assetOptions(url: url, headers: headers, allowUnsupported: false))
        if #available(iOS 16.0, *) {
            XCTAssertEqual(options[AVURLAssetHTTPUserAgentKey] as? String, "FrpAgent/1.0")
        }
        let cookies = try XCTUnwrap(options[AVURLAssetHTTPCookiesKey] as? [HTTPCookie])
        XCTAssertEqual(cookies.map(\.name), ["sid", "theme"])
        XCTAssertEqual(cookies.map(\.value), ["1", "dark"])
        XCTAssertEqual(cookies.map(\.domain), ["radio.example", "radio.example"])
        XCTAssertEqual(cookies.map(\.path), ["/", "/"])
        XCTAssertNil(options["AVURLAssetHTTPHeaderFieldsKey"])
        XCTAssertEqual(unsentHeaderNames(headers, allowUnsupported: false), ["X-Token"])
    }

    func testOtherHeadersOnlyIsNil() {
        XCTAssertNil(assetOptions(url: url, headers: ["X-Token": "secret"], allowUnsupported: false))
    }

    func testOptInSendsEveryHeaderThroughHeaderFields() throws {
        let options = try XCTUnwrap(assetOptions(url: url, headers: headers, allowUnsupported: true))
        XCTAssertEqual(options["AVURLAssetHTTPHeaderFieldsKey"] as? [String: String], headers)
        XCTAssertEqual(options.count, 1)
        XCTAssertEqual(unsentHeaderNames(headers, allowUnsupported: true), [])
    }

    func testNoHeadersIsNil() {
        XCTAssertNil(assetOptions(url: url, headers: [:], allowUnsupported: false))
        XCTAssertNil(assetOptions(url: url, headers: [:], allowUnsupported: true))
    }
}

private final class FakeFetch: ArtworkFetchTask {
    let url: URL
    let completion: @MainActor @Sendable (UIImage?) -> Void
    private(set) var cancelled = false

    init(url: URL, completion: @escaping @MainActor @Sendable (UIImage?) -> Void) {
        self.url = url
        self.completion = completion
    }

    func cancel() { cancelled = true }
}

private final class FakeFetcher: ArtworkFetching {
    private(set) var fetches: [FakeFetch] = []

    func fetch(_ url: URL, completion: @escaping @MainActor @Sendable (UIImage?) -> Void) -> any ArtworkFetchTask {
        let fetch = FakeFetch(url: url, completion: completion)
        fetches.append(fetch)
        return fetch
    }
}

private func solidImage(_ size: CGFloat) -> UIImage {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    return UIGraphicsImageRenderer(size: CGSize(width: size, height: size), format: format).image { context in
        UIColor.red.setFill()
        context.fill(CGRect(x: 0, y: 0, width: size, height: size))
    }
}

private func snapshot(
    status: RadioPlaybackStatus = .playing,
    sources: [RadioSourceInfo],
    index: Int? = 0,
    title: String? = nil
) -> RadioPlayerSnapshot {
    RadioPlayerSnapshot(status: status, sources: sources, currentIndex: index, nowPlayingTitle: title, volume: 1, error: nil)
}

class NowPlayingInfoTests: XCTestCase {
    private let station = RadioSourceInfo(url: "https://a.example/s", title: "Station A")

    func testRateIsOneOnlyWhilePlaying() throws {
        for status in [RadioPlaybackStatus.idle, .loading, .playing, .paused, .error] {
            let info = try XCTUnwrap(nowPlayingInfo(for: snapshot(status: status, sources: [station]), appName: "App", artwork: nil))
            XCTAssertEqual(info[MPNowPlayingInfoPropertyPlaybackRate] as? Double, status == .playing ? 1 : 0, "\(status)")
            XCTAssertEqual(info[MPNowPlayingInfoPropertyIsLiveStream] as? Bool, true)
            XCTAssertEqual(info[MPMediaItemPropertyMediaType] as? UInt, MPMediaType.anyAudio.rawValue)
            XCTAssertEqual(info[MPNowPlayingInfoPropertyMediaType] as? UInt, MPNowPlayingInfoMediaType.audio.rawValue)
        }
    }

    func testTitleAndArtistFollowTheIcyTitleOrTheStation() throws {
        let withIcy = try XCTUnwrap(nowPlayingInfo(for: snapshot(sources: [station], title: "Artist - Song"), appName: "App", artwork: nil))
        XCTAssertEqual(withIcy[MPMediaItemPropertyTitle] as? String, "Artist - Song")
        XCTAssertEqual(withIcy[MPMediaItemPropertyArtist] as? String, "Station A")

        let without = try XCTUnwrap(nowPlayingInfo(for: snapshot(sources: [station]), appName: "App", artwork: nil))
        XCTAssertEqual(without[MPMediaItemPropertyTitle] as? String, "Station A")
        XCTAssertEqual(without[MPMediaItemPropertyArtist] as? String, "App")

        let untitled = RadioSourceInfo(url: "https://b.example/s")
        let bare = try XCTUnwrap(nowPlayingInfo(for: snapshot(sources: [untitled]), appName: "App", artwork: nil))
        XCTAssertEqual(bare[MPMediaItemPropertyTitle] as? String, "App")
        let bareIcy = try XCTUnwrap(nowPlayingInfo(for: snapshot(sources: [untitled], title: "T"), appName: "App", artwork: nil))
        XCTAssertEqual(bareIcy[MPMediaItemPropertyArtist] as? String, "App")
    }

    func testIcyTitleIsDroppedOnError() throws {
        let info = try XCTUnwrap(nowPlayingInfo(for: snapshot(status: .error, sources: [station], title: "Old"), appName: "App", artwork: nil))
        XCTAssertEqual(info[MPMediaItemPropertyTitle] as? String, "Station A")
    }

    func testArtworkIsIncludedOnlyWhenGiven() throws {
        let artwork = MPMediaItemArtwork(boundsSize: CGSize(width: 1, height: 1)) { @Sendable _ in UIImage() }
        XCTAssertNotNil(nowPlayingInfo(for: snapshot(sources: [station]), appName: "App", artwork: artwork)?[MPMediaItemPropertyArtwork])
        XCTAssertNil(nowPlayingInfo(for: snapshot(sources: [station]), appName: "App", artwork: nil)?[MPMediaItemPropertyArtwork])
    }

    func testNoCurrentSourceGivesNoInfo() {
        XCTAssertNil(nowPlayingInfo(for: snapshot(sources: [station], index: nil), appName: "App", artwork: nil))
    }
}

@MainActor
class NowPlayingPublisherTests: XCTestCase {
    private var written: [[String: Any]?] = []
    private var states: [MPNowPlayingPlaybackState] = []
    private let fetcher = FakeFetcher()
    private lazy var publisher = NowPlayingPublisher(
        fetcher: fetcher, appName: "App",
        write: { [unowned self] in written.append($0) },
        writeState: { [unowned self] in states.append($0) }
    )

    private func source(_ name: String, artwork: String? = nil) -> RadioSourceInfo {
        RadioSourceInfo(url: "https://\(name).example/s", title: name, artwork: artwork)
    }

    private var lastInfo: [String: Any]? { written.last ?? nil }

    private func artworkSize(_ info: [String: Any]?) -> CGSize? {
        (info?[MPMediaItemPropertyArtwork] as? MPMediaItemArtwork)?.bounds.size
    }

    func testNothingIsWrittenBeforePlayIsRequested() {
        publisher.render(snapshot(status: .paused, sources: [source("A", artwork: "https://art.example/a.png")]), active: false)
        XCTAssertTrue(written.isEmpty)
        XCTAssertTrue(fetcher.fetches.isEmpty)
        XCTAssertTrue(states.isEmpty)
    }

    func testPlaybackStateFollowsTheStatusAndStopsOnClear() {
        let list = [source("A")]
        publisher.render(snapshot(status: .loading, sources: list), active: true)
        publisher.render(snapshot(status: .playing, sources: list), active: true)
        publisher.render(snapshot(status: .paused, sources: list), active: true)
        publisher.render(snapshot(status: .error, sources: list), active: true)
        publisher.render(snapshot(status: .paused, sources: list), active: false)
        XCTAssertEqual(states, [.playing, .playing, .paused, .paused, .stopped])
    }

    func testBecomingInactiveClearsAndCancelsTheDownload() {
        let list = [source("A", artwork: "https://art.example/a.png")]
        publisher.render(snapshot(sources: list), active: true)
        XCTAssertNotNil(lastInfo)
        publisher.render(snapshot(status: .paused, sources: list), active: false)
        XCTAssertEqual(written.count, 2)
        XCTAssertNil(lastInfo)
        XCTAssertTrue(fetcher.fetches[0].cancelled)
    }

    func testEmptySourcesClear() {
        publisher.render(snapshot(sources: [source("A")]), active: true)
        publisher.render(.idle, active: true)
        XCTAssertNil(lastInfo)
    }

    func testStatusChangesRewriteTheRate() {
        let list = [source("A")]
        publisher.render(snapshot(status: .loading, sources: list), active: true)
        XCTAssertEqual(lastInfo?[MPNowPlayingInfoPropertyPlaybackRate] as? Double, 0)
        publisher.render(snapshot(status: .playing, sources: list), active: true)
        XCTAssertEqual(lastInfo?[MPNowPlayingInfoPropertyPlaybackRate] as? Double, 1)
        publisher.render(snapshot(status: .playing, sources: list), active: true)
        XCTAssertEqual(written.count, 2)
    }

    func testSlowArtworkOfASourceThatWasLeftNeverAppearsOnTheLastOne() {
        let a = source("A", artwork: "https://art.example/a.png")
        let b = source("B", artwork: "https://art.example/b.png")
        let c = source("C", artwork: "https://art.example/c.png")
        let list = [a, b, c]
        publisher.render(snapshot(sources: list, index: 0), active: true)
        publisher.render(snapshot(sources: list, index: 1), active: true)
        publisher.render(snapshot(sources: list, index: 2), active: true)
        XCTAssertEqual(fetcher.fetches.map(\.url.lastPathComponent), ["a.png", "b.png", "c.png"])
        XCTAssertTrue(fetcher.fetches[0].cancelled)
        XCTAssertTrue(fetcher.fetches[1].cancelled)

        fetcher.fetches[0].completion(solidImage(10))
        fetcher.fetches[1].completion(solidImage(20))
        XCTAssertNil(artworkSize(lastInfo))
        fetcher.fetches[2].completion(solidImage(30))
        XCTAssertEqual(artworkSize(lastInfo), CGSize(width: 30, height: 30))
    }

    func testReturningToAnArtworkStringIgnoresTheEarlierDownload() {
        let a = source("A", artwork: "https://art.example/a.png")
        let b = source("B")
        publisher.render(snapshot(sources: [a, b], index: 0), active: true)
        publisher.render(snapshot(sources: [a, b], index: 1), active: true)
        publisher.render(snapshot(sources: [a, b], index: 0), active: true)
        XCTAssertEqual(fetcher.fetches.count, 2)
        fetcher.fetches[0].completion(solidImage(10))
        XCTAssertNil(artworkSize(lastInfo))
        fetcher.fetches[1].completion(solidImage(20))
        XCTAssertEqual(artworkSize(lastInfo), CGSize(width: 20, height: 20))
    }

    func testSourceWithoutArtworkShowsNoneAfterOneWithArtwork() {
        let a = source("A", artwork: "https://art.example/a.png")
        let b = source("B")
        publisher.render(snapshot(sources: [a, b], index: 0), active: true)
        fetcher.fetches[0].completion(solidImage(10))
        XCTAssertNotNil(artworkSize(lastInfo))
        publisher.render(snapshot(sources: [a, b], index: 1), active: true)
        XCTAssertNil(artworkSize(lastInfo))
        XCTAssertEqual(lastInfo?[MPMediaItemPropertyTitle] as? String, "B")
    }

    func testCachedArtworkIsReusedWithoutAnotherDownload() {
        let a = source("A", artwork: "https://art.example/a.png")
        let b = source("B")
        publisher.render(snapshot(sources: [a, b], index: 0), active: true)
        fetcher.fetches[0].completion(solidImage(10))
        publisher.render(snapshot(sources: [a, b], index: 1), active: true)
        publisher.render(snapshot(sources: [a, b], index: 0), active: true)
        XCTAssertEqual(fetcher.fetches.count, 1)
        XCTAssertEqual(artworkSize(lastInfo), CGSize(width: 10, height: 10))
    }

    func testArtworkFileLoadsFromDiskWithoutDownloading() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("frp-artwork-\(UUID().uuidString).png")
        try XCTUnwrap(solidImage(12).pngData()).write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        var asset = source("A", artwork: "assets/a.png")
        asset.artworkFilePath = file.path
        publisher.render(snapshot(sources: [asset]), active: true)
        XCTAssertTrue(fetcher.fetches.isEmpty)
        XCTAssertEqual(artworkSize(lastInfo), CGSize(width: 12, height: 12))
    }

    func testCoreClearsWhenStopped() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources([source("A")])
        XCTAssertNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
        try core.play()
        XCTAssertNotNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
        core.stop()
        XCTAssertNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
        try core.play()
        try core.setSources([])
        XCTAssertNil(MPNowPlayingInfoCenter.default().nowPlayingInfo)
    }
}

class InterruptionPolicyTests: XCTestCase {
    func testBeganNeedsPlayIntent() {
        XCTAssertFalse(interruptionBeginsPlayback(playIntent: false, reasonRaw: nil, appWasSuspendedIsReal: true))
        XCTAssertTrue(interruptionBeginsPlayback(playIntent: true, reasonRaw: nil, appWasSuspendedIsReal: true))
        XCTAssertTrue(interruptionBeginsPlayback(playIntent: true, reasonRaw: 0, appWasSuspendedIsReal: false))
    }

    func testAppWasSuspendedIsIgnoredOnlyWhereItIsNotARealInterruption() {
        XCTAssertFalse(interruptionBeginsPlayback(playIntent: true, reasonRaw: 1, appWasSuspendedIsReal: false))
        XCTAssertTrue(interruptionBeginsPlayback(playIntent: true, reasonRaw: 1, appWasSuspendedIsReal: true))
        XCTAssertTrue(interruptionBeginsPlayback(playIntent: true, reasonRaw: 2, appWasSuspendedIsReal: false))
    }

    func testResumeNeedsInterruptionIntentAndShouldResume() {
        XCTAssertTrue(resumesAfterInterruption(interrupted: true, playIntent: true, shouldResume: true))
        XCTAssertFalse(resumesAfterInterruption(interrupted: true, playIntent: true, shouldResume: false))
        XCTAssertFalse(resumesAfterInterruption(interrupted: true, playIntent: false, shouldResume: true))
        XCTAssertFalse(resumesAfterInterruption(interrupted: false, playIntent: true, shouldResume: true))
    }

    func testRouteLossActions() {
        XCTAssertEqual(routeLossAction(reason: .oldDeviceUnavailable, playerPaused: true), .clearIntentNow)
        XCTAssertEqual(routeLossAction(reason: .oldDeviceUnavailable, playerPaused: false), .clearIntentWhenPaused)
        XCTAssertEqual(routeLossAction(reason: .newDeviceAvailable, playerPaused: false), .ignore)
        XCTAssertEqual(routeLossAction(reason: .categoryChange, playerPaused: true), .ignore)
    }

    func testPendingRouteLossClearsOnlyOnceThePlayerPauses() {
        XCTAssertTrue(routeLossClearsIntent(pendingRouteLoss: true, playerPaused: true))
        XCTAssertFalse(routeLossClearsIntent(pendingRouteLoss: true, playerPaused: false))
        XCTAssertFalse(routeLossClearsIntent(pendingRouteLoss: false, playerPaused: true))
    }

    func testRouteSharingPolicy() {
        XCTAssertEqual(routeSharingPolicy(longFormAudio: true), .longFormAudio)
        XCTAssertEqual(routeSharingPolicy(longFormAudio: false), .default)
    }

    func testLongFormAudioOptionDefaultsOff() {
        XCTAssertFalse(RadioPlayerOptionsInfo().longFormAudio)
    }
}

@MainActor
private final class StubRestoreProvider: RadioPlayerRestoreProvider {
    var result: RestoredPlayer?
    private(set) var asked = 0

    init(_ result: RestoredPlayer?) { self.result = result }

    func restore() -> RestoredPlayer? {
        asked += 1
        return result
    }
}

@MainActor
class RestoreProviderTests: XCTestCase {
    private let list = (0..<3).map { RadioSourceInfo(url: "https://s\($0).example/s", title: "S\($0)") }

    override func setUpWithError() throws {
        RadioPlayerCore.setRestoreProvider(nil)
        RadioPlayerCore.setAssetPathResolver(nil)
        try RadioPlayerCore.acquire().setSources([])
    }

    override func tearDownWithError() throws {
        RadioPlayerCore.setRestoreProvider(nil)
        RadioPlayerCore.setAssetPathResolver(nil)
        try RadioPlayerCore.acquire().setSources([])
    }

    func testProviderRestoresListAndIndexWithoutPlaying() {
        let provider = StubRestoreProvider(RestoredPlayer(sources: list, currentIndex: 2))
        RadioPlayerCore.setRestoreProvider(provider)
        let core = RadioPlayerCore.acquire()
        let snapshot = core.restoreIfNeeded()
        XCTAssertEqual(snapshot.sources, list)
        XCTAssertEqual(snapshot.currentIndex, 2)
        XCTAssertEqual(snapshot.status, .paused)
        XCTAssertNil(snapshot.error)
        XCTAssertEqual(core.snapshot, snapshot)
    }

    func testProviderIsAskedOnlyOnce() throws {
        let provider = StubRestoreProvider(RestoredPlayer(sources: list, currentIndex: 1))
        RadioPlayerCore.setRestoreProvider(provider)
        let core = RadioPlayerCore.acquire()
        core.restoreIfNeeded()
        try core.setSources([])
        core.restoreIfNeeded()
        XCTAssertEqual(provider.asked, 1)
        XCTAssertTrue(core.snapshot.sources.isEmpty)
    }

    func testNoProviderRestoresNothing() {
        let core = RadioPlayerCore.acquire()
        let snapshot = core.restoreIfNeeded()
        XCTAssertTrue(snapshot.sources.isEmpty)
        XCTAssertEqual(snapshot.status, .idle)
    }

    func testProviderReturningNilRestoresNothing() {
        let provider = StubRestoreProvider(nil)
        RadioPlayerCore.setRestoreProvider(provider)
        let snapshot = RadioPlayerCore.acquire().restoreIfNeeded()
        XCTAssertTrue(snapshot.sources.isEmpty)
        XCTAssertEqual(snapshot.status, .idle)
        XCTAssertEqual(provider.asked, 1)
    }

    func testExistingSourcesAreNotReplacedOrAsked() throws {
        let provider = StubRestoreProvider(RestoredPlayer(sources: list, currentIndex: 0))
        RadioPlayerCore.setRestoreProvider(provider)
        let core = RadioPlayerCore.acquire()
        let own = [RadioSourceInfo(url: "https://own.example/s")]
        try core.setSources(own)
        core.restoreIfNeeded()
        XCTAssertEqual(core.snapshot.sources, own)
        XCTAssertEqual(provider.asked, 0)
    }

    func testIndexOutsideTheListStartsAtZero() {
        RadioPlayerCore.setRestoreProvider(StubRestoreProvider(RestoredPlayer(sources: list, currentIndex: 9)))
        XCTAssertEqual(RadioPlayerCore.acquire().restoreIfNeeded().currentIndex, 0)
    }

    func testRegisteringAProviderAgainAllowsAnotherAsk() throws {
        let core = RadioPlayerCore.acquire()
        core.restoreIfNeeded()
        RadioPlayerCore.setRestoreProvider(StubRestoreProvider(RestoredPlayer(sources: list, currentIndex: 1)))
        XCTAssertEqual(core.restoreIfNeeded().currentIndex, 1)
    }

    func testAssetArtworkIsResolvedToAFileAndHttpIsNot() throws {
        RadioPlayerCore.setAssetPathResolver { "/files/\($0)" }
        let core = RadioPlayerCore.acquire()
        let snapshot = try core.setSources([
            RadioSourceInfo(url: "https://a.example/s", artwork: "assets/a.png"),
            RadioSourceInfo(url: "https://b.example/s", artwork: "https://art.example/b.png"),
            RadioSourceInfo(url: "https://c.example/s"),
        ])
        XCTAssertEqual(snapshot.sources.map(\.artworkFilePath), ["/files/assets/a.png", nil, nil])
    }

    func testCoreCanBeFilledAndPlayedFromSwift() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources(list, initialIndex: 1)
        XCTAssertEqual(try core.play(at: 2).status, .loading)
        XCTAssertEqual(core.snapshot.currentIndex, 2)
        XCTAssertEqual(core.pause().status, .paused)
    }
}

@MainActor
class BridgeSnapshotTests: XCTestCase {
    override func tearDownWithError() throws {
        try RadioPlayerCore.acquire().setSources([])
    }

    func testObserverSnapshotAndPigeonMessageCarryTheSameValues() throws {
        let core = RadioPlayerCore.acquire()
        try core.setSources([])
        var observed: [RadioPlayerSnapshot] = []
        let observation = core.observe { observed.append($0) }
        try core.setSources([
            RadioSourceInfo(url: "https://a.example/s", id: "a", title: "A", artwork: "https://art.example/a.png", headers: ["X": "1"]),
            RadioSourceInfo(url: "not a url", title: "Broken"),
        ], initialIndex: 1)
        core.setVolume(0.25)
        try core.play()
        let last = try XCTUnwrap(observed.last)
        XCTAssertEqual(last, core.snapshot)
        for snapshot in observed {
            let message = snapshot.message(withSources: true)
            XCTAssertEqual(message.status, PlaybackStatusMessage.from(snapshot.status))
            XCTAssertEqual(message.sources!.map(\.id), snapshot.sources.map(\.id))
            XCTAssertEqual(message.sources!.map(\.url), snapshot.sources.map(\.url))
            XCTAssertEqual(message.sources!.map(\.title), snapshot.sources.map(\.title))
            XCTAssertEqual(message.sources!.map(\.artwork), snapshot.sources.map(\.artwork))
            XCTAssertEqual(message.sources!.map(\.headers), snapshot.sources.map(\.headers))
            XCTAssertEqual(message.currentIndex, snapshot.currentIndex.map(Int64.init))
            XCTAssertEqual(message.nowPlayingTitle, snapshot.nowPlayingTitle)
            XCTAssertEqual(message.volume, Double(snapshot.volume))
            XCTAssertEqual(message.error?.message, snapshot.error?.message)
        }
        let message = last.message(withSources: true)
        XCTAssertEqual(message.status, .error)
        XCTAssertEqual(message.currentIndex, 1)
        XCTAssertEqual(message.volume, 0.25)
        XCTAssertEqual(message.error?.code, .invalidSource)
        XCTAssertEqual(message.sources?.first?.headers, ["X": "1"])
        withExtendedLifetime(observation) {}
    }
}

class RestoreStoreTests: XCTestCase {
    private func parse(_ json: String) -> RestoredPlayer? { RestoreStore.parse(Data(json.utf8)) }

    func testValidFileGivesSourcesAndIndex() throws {
        let restored = try XCTUnwrap(parse("""
        {"version":1,"currentIndex":1,"sources":[
          {"id":"a","url":"https://a.example/s","title":"A","artwork":"assets/a.png"},
          {"id":"","url":"https://b.example/s"}]}
        """))
        XCTAssertEqual(restored.currentIndex, 1)
        XCTAssertEqual(restored.sources, [
            RadioSourceInfo(url: "https://a.example/s", id: "a", title: "A", artwork: "assets/a.png"),
            RadioSourceInfo(url: "https://b.example/s"),
        ])
        XCTAssertEqual(restored.sources[1].id, "https://b.example/s")
    }

    func testCorruptFileIsNil() {
        XCTAssertNil(parse("{not json"))
        XCTAssertNil(parse("[]"))
        XCTAssertNil(parse("{\"version\":1,\"sources\":[{\"url\":\"https://a.example/s\"}]}"))
    }

    func testWrongVersionIsNil() {
        XCTAssertNil(parse("{\"version\":2,\"currentIndex\":0,\"sources\":[{\"url\":\"https://a.example/s\"}]}"))
        XCTAssertNil(parse("{\"currentIndex\":0,\"sources\":[{\"url\":\"https://a.example/s\"}]}"))
    }

    func testEmptySourcesOrASourceWithoutAUrlIsNil() {
        XCTAssertNil(parse("{\"version\":1,\"currentIndex\":0,\"sources\":[]}"))
        XCTAssertNil(parse("{\"version\":1,\"currentIndex\":0,\"sources\":[{\"title\":\"A\"}]}"))
    }

    func testMissingFileIsNilAndAWrittenFileIsRead() throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("frp-restore-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        XCTAssertNil(RestoreStore.read(from: directory))
        let json = "{\"version\":1,\"currentIndex\":0,\"sources\":[{\"url\":\"https://a.example/s\"}]}"
        try Data(json.utf8).write(to: directory.appendingPathComponent(RestoreStore.fileName))
        XCTAssertEqual(RestoreStore.read(from: directory)?.sources.count, 1)
    }
}

class SourcesDeltaTests: XCTestCase {
    private let first = [RadioSourceInfo(url: "https://a.example/s", title: "A"), RadioSourceInfo(url: "https://b.example/s")]
    private let second = [RadioSourceInfo(url: "https://c.example/s")]

    private func snapshot(_ sources: [RadioSourceInfo], volume: Float = 1) -> RadioPlayerSnapshot {
        RadioPlayerSnapshot(status: .paused, sources: sources, currentIndex: 0, nowPlayingTitle: nil, volume: volume, error: nil)
    }

    func testTheFirstEventCarriesTheFullList() {
        var delta = SourcesDelta()
        XCTAssertEqual(delta.event(snapshot(first)).sources?.map(\.id), ["https://a.example/s", "https://b.example/s"])
    }

    func testAnEventWithTheSameListCarriesNone() {
        var delta = SourcesDelta()
        _ = delta.event(snapshot(first))
        XCTAssertNil(delta.event(snapshot(first, volume: 0.5)).sources)
    }

    func testTheEventAfterAListChangeCarriesTheNewListOnce() {
        var delta = SourcesDelta()
        _ = delta.event(snapshot(first))
        XCTAssertEqual(delta.event(snapshot(second)).sources?.map(\.id), ["https://c.example/s"])
        XCTAssertNil(delta.event(snapshot(second)).sources)
    }

    func testARetitledSourceCountsAsAChange() {
        var delta = SourcesDelta()
        _ = delta.event(snapshot(first))
        let retitled = [RadioSourceInfo(url: "https://a.example/s", title: "A2"), first[1]]
        XCTAssertNotNil(delta.event(snapshot(retitled)).sources)
    }

    func testEachReceiverTracksItsOwnList() {
        var one = SourcesDelta()
        var other = SourcesDelta()
        _ = one.event(snapshot(first))
        XCTAssertNil(one.event(snapshot(first)).sources)
        XCTAssertNotNil(other.event(snapshot(first)).sources)
    }

    func testAnEmptyListIsStillSentOnceToANewReceiver() {
        var delta = SourcesDelta()
        XCTAssertEqual(delta.event(snapshot([])).sources?.count, 0)
        XCTAssertNil(delta.event(snapshot([])).sources)
    }

    func testAReplyMessageCanOmitTheList() {
        XCTAssertNil(snapshot(first).message(withSources: false).sources)
        XCTAssertEqual(snapshot(first).message(withSources: true).sources?.count, 2)
    }
}
