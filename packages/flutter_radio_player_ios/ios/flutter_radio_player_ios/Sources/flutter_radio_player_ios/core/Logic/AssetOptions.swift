import AVFoundation

private let unsupportedHeaderFieldsKey = "AVURLAssetHTTPHeaderFieldsKey"

func assetOptions(url: URL, headers: [String: String], allowUnsupported: Bool) -> [String: Any]? {
    guard !headers.isEmpty else { return nil }
    if allowUnsupported { return [unsupportedHeaderFieldsKey: headers] }
    var options: [String: Any] = [:]
    for (name, value) in headers {
        switch name.lowercased() {
        case "user-agent":
            if #available(iOS 16.0, *) { options[AVURLAssetHTTPUserAgentKey] = value }
        case "cookie":
            let cookies = cookies(from: value, for: url)
            if !cookies.isEmpty { options[AVURLAssetHTTPCookiesKey] = cookies }
        default:
            break
        }
    }
    return options.isEmpty ? nil : options
}

func unsentHeaderNames(_ headers: [String: String], allowUnsupported: Bool) -> [String] {
    guard !allowUnsupported else { return [] }
    return headers.keys.filter { !["user-agent", "cookie"].contains($0.lowercased()) }.sorted()
}

func cookies(from header: String, for url: URL) -> [HTTPCookie] {
    guard let host = url.host else { return [] }
    return header.split(separator: ";").compactMap { pair in
        let parts = pair.split(separator: "=", maxSplits: 1).map { $0.trimmingCharacters(in: .whitespaces) }
        guard parts.count == 2, !parts[0].isEmpty else { return nil }
        return HTTPCookie(properties: [.name: parts[0], .value: parts[1], .domain: host, .path: "/"])
    }
}
