import CoreMedia
import Foundation

enum StreamEnd: Equatable {
    case stop
    case reconnect
    case probe
}

/// AVPlayer reports an indefinite duration for a finite progressive file as well as for a live stream, so
/// only a numeric duration (an ended HLS playlist) and the ICY metadata track settle the question alone.
func streamEnd(duration: CMTime, hasMetadataTrack: Bool) -> StreamEnd {
    if duration.isNumeric { return .stop }
    return hasMetadataTrack ? .reconnect : .probe
}

func isFiniteResponse(_ response: HTTPURLResponse) -> Bool {
    guard (200..<300).contains(response.statusCode), response.expectedContentLength >= 0 else { return false }
    if response.mimeType?.lowercased().contains("mpegurl") == true { return false }
    return !response.allHeaderFields.keys.contains { ($0 as? String)?.lowercased().hasPrefix("icy-") == true }
}

func probeHeaders(_ headers: [String: String], allowUnsupported: Bool) -> [String: String] {
    headers.filter { allowUnsupported || ["user-agent", "cookie"].contains($0.key.lowercased()) }
}

final class StreamProbe: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let lock = NSLock()
    private var completion: (@Sendable (Bool) -> Void)?
    private var session: URLSession?

    init(url: URL, headers: [String: String], completion: @escaping @Sendable (Bool) -> Void) {
        self.completion = completion
        super.init()
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.cachePolicy = .reloadIgnoringLocalCacheData
        for (name, value) in headers { request.setValue(value, forHTTPHeaderField: name) }
        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        self.session = session
        session.dataTask(with: request).resume()
    }

    func cancel() {
        finish(finite: false, notify: false)
    }

    func urlSession(
        _ session: URLSession,
        dataTask: URLSessionDataTask,
        didReceive response: URLResponse,
        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
    ) {
        completionHandler(.cancel)
        finish(finite: (response as? HTTPURLResponse).map(isFiniteResponse) ?? false, notify: true)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        finish(finite: false, notify: true)
    }

    private func finish(finite: Bool, notify: Bool) {
        lock.lock()
        let done = completion
        completion = nil
        let session = session
        self.session = nil
        lock.unlock()
        session?.invalidateAndCancel()
        if notify { done?(finite) }
    }
}
