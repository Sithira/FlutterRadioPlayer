import CarPlay
import CoreMedia
import UIKit
import flutter_radio_player_ios

@objc(CarPlaySceneDelegate)
@MainActor
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var interfaceController: CPInterfaceController?
    private var listTemplate: CPListTemplate?
    private var observation: RadioPlayerObservation?
    private var shownSources: [RadioSourceInfo] = []
    private var items: [CPListItem] = []
    private var images: [String: UIImage] = [:]
    private var imageTasks: [String: URLSessionDataTask] = [:]

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didConnect interfaceController: CPInterfaceController
    ) {
        self.interfaceController = interfaceController
        let core = RadioPlayerCore.acquire()
        core.restoreIfNeeded()
        let template = CPListTemplate(title: "Stations", sections: [])
        listTemplate = template
        render(core.snapshot)
        observation = core.observe { [weak self] in self?.render($0) }
        interfaceController.setRootTemplate(template, animated: false, completion: nil)
    }

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didDisconnectInterfaceController interfaceController: CPInterfaceController
    ) {
        observation?.invalidate()
        observation = nil
        imageTasks.values.forEach { $0.cancel() }
        imageTasks = [:]
        listTemplate = nil
        items = []
        shownSources = []
        self.interfaceController = nil
    }

    private func render(_ snapshot: RadioPlayerSnapshot) {
        if snapshot.sources != shownSources {
            shownSources = snapshot.sources
            items = snapshot.sources.indices.map(makeItem)
            listTemplate?.updateSections([CPListSection(items: items)])
        }
        for (index, item) in items.enumerated() {
            let current = index == snapshot.currentIndex
            let playing = current && (snapshot.status == .playing || snapshot.status == .loading)
            let detailText = current ? snapshot.nowPlayingTitle ?? detail(of: shownSources[index]) : detail(of: shownSources[index])
            if item.isPlaying != playing { item.isPlaying = playing }
            if item.detailText != detailText { item.setDetailText(detailText) }
        }
    }

    private func makeItem(at index: Int) -> CPListItem {
        let source = shownSources[index]
        let item = CPListItem(text: source.title ?? source.url, detailText: detail(of: source))
        item.playingIndicatorLocation = .trailing
        loadImage(of: source)
        if let artwork = source.artwork, let image = images[artwork] { item.setImage(image) }
        if #available(iOS 26.4, *) {
            item.playbackConfiguration = CPPlaybackConfiguration(
                preferredPresentation: .audio, playbackAction: .play, elapsedTime: .zero, duration: .zero
            )
        }
        item.handler = { [weak self] _, completion in
            self?.select(index)
            completion()
        }
        return item
    }

    private func select(_ index: Int) {
        _ = try? RadioPlayerCore.acquire().play(at: index)
        guard let interfaceController, interfaceController.topTemplate !== CPNowPlayingTemplate.shared else { return }
        interfaceController.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
    }

    private func detail(of source: RadioSourceInfo) -> String? {
        URL(string: source.url)?.host
    }

    private func loadImage(of source: RadioSourceInfo) {
        guard let artwork = source.artwork, !artwork.isEmpty, images[artwork] == nil, imageTasks[artwork] == nil else { return }
        if let path = source.artworkFilePath {
            if let image = UIImage(contentsOfFile: path) { images[artwork] = image }
            return
        }
        guard artwork.hasPrefix("http://") || artwork.hasPrefix("https://"), let url = URL(string: artwork) else { return }
        let task = URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
            guard let image = data.flatMap({ UIImage(data: $0) }) else { return }
            DispatchQueue.main.async {
                MainActor.assumeIsolated { self?.imageLoaded(image, for: artwork) }
            }
        }
        imageTasks[artwork] = task
        task.resume()
    }

    private func imageLoaded(_ image: UIImage, for artwork: String) {
        imageTasks[artwork] = nil
        images[artwork] = image
        for (item, source) in zip(items, shownSources) where source.artwork == artwork {
            item.setImage(image)
        }
    }
}
