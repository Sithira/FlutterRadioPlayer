import Foundation
import MediaPlayer
import UIKit

protocol ArtworkFetchTask {
    func cancel()
}

protocol ArtworkFetching {
    func fetch(_ url: URL, completion: @escaping @MainActor @Sendable (UIImage?) -> Void) -> any ArtworkFetchTask
}

extension URLSessionTask: ArtworkFetchTask {}

struct URLSessionArtworkFetcher: ArtworkFetching {
    func fetch(_ url: URL, completion: @escaping @MainActor @Sendable (UIImage?) -> Void) -> any ArtworkFetchTask {
        let task = URLSession.shared.dataTask(with: url) { data, _, _ in
            let image = data.flatMap { UIImage(data: $0) }
            DispatchQueue.main.async { MainActor.assumeIsolated { completion(image) } }
        }
        task.resume()
        return task
    }
}

@MainActor
final class NowPlayingPublisher {
    private let fetcher: any ArtworkFetching
    private let appName: String
    private let write: @MainActor ([String: Any]?) -> Void
    private let writeState: @MainActor (MPNowPlayingPlaybackState) -> Void

    private var input: (snapshot: RadioPlayerSnapshot, active: Bool)?
    private var published = false
    private var cache: [String: MPMediaItemArtwork] = [:]
    private var loadingKey: String?
    private var loadTask: (any ArtworkFetchTask)?
    private var loadGeneration = 0

    init(
        fetcher: any ArtworkFetching = URLSessionArtworkFetcher(),
        appName: String = NowPlayingPublisher.defaultAppName,
        write: @escaping @MainActor ([String: Any]?) -> Void = { MPNowPlayingInfoCenter.default().nowPlayingInfo = $0 },
        writeState: @escaping @MainActor (MPNowPlayingPlaybackState) -> Void = { MPNowPlayingInfoCenter.default().playbackState = $0 }
    ) {
        self.fetcher = fetcher
        self.appName = appName
        self.write = write
        self.writeState = writeState
    }

    nonisolated static var defaultAppName: String {
        Bundle.main.infoDictionary?["CFBundleDisplayName"] as? String
            ?? Bundle.main.infoDictionary?["CFBundleName"] as? String ?? ""
    }

    func render(_ snapshot: RadioPlayerSnapshot, active: Bool) {
        if let input, input.snapshot == snapshot, input.active == active { return }
        input = (snapshot, active)
        publish()
    }

    private func publish() {
        guard let input, input.active, let source = input.snapshot.currentSource else {
            clear()
            return
        }
        syncArtwork(for: source)
        let artwork = loadingKey.flatMap { cache[$0] }
        write(nowPlayingInfo(for: input.snapshot, appName: appName, artwork: artwork))
        writeState(input.snapshot.status == .playing || input.snapshot.status == .loading ? .playing : .paused)
        published = true
    }

    private func clear() {
        cancelLoad()
        cache = [:]
        guard published else { return }
        published = false
        write(nil)
        writeState(.stopped)
    }

    private func cancelLoad() {
        loadGeneration += 1
        loadTask?.cancel()
        loadTask = nil
        loadingKey = nil
    }

    private func syncArtwork(for source: RadioSourceInfo) {
        let key = source.artwork.flatMap { $0.isEmpty ? nil : $0 }
        guard key != loadingKey else { return }
        cancelLoad()
        loadingKey = key
        guard let key, cache[key] == nil else { return }
        if let file = source.artworkFilePath {
            if let image = UIImage(contentsOfFile: file) { cache[key] = Self.artwork(from: image) }
            return
        }
        guard let url = playableURL(key) else { return }
        let generation = loadGeneration
        loadTask = fetcher.fetch(url) { [weak self] image in
            self?.artworkLoaded(image, key: key, generation: generation)
        }
    }

    private func artworkLoaded(_ image: UIImage?, key: String, generation: Int) {
        guard generation == loadGeneration, key == loadingKey,
              key == input?.snapshot.currentSource?.artwork else { return }
        loadTask = nil
        guard let image else { return }
        cache[key] = Self.artwork(from: image)
        publish()
    }

    private static func artwork(from image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { @Sendable _ in image }
    }
}
