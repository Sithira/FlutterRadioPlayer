import Foundation
import flutter_radio_player_ios

enum RestoreStore {
    static let fileName = "radio_player_restore.json"
    private static let formatVersion = 1

    static func directory() -> URL? {
        guard let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
            return nil
        }
        try? FileManager.default.createDirectory(at: support, withIntermediateDirectories: true)
        return support
    }

    static func read(from directory: URL? = directory()) -> RestoredPlayer? {
        guard let data = try? Data(contentsOf: (directory ?? URL(fileURLWithPath: "/")).appendingPathComponent(fileName)) else {
            return nil
        }
        return parse(data)
    }

    static func parse(_ data: Data) -> RestoredPlayer? {
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              json["version"] as? Int == formatVersion,
              let currentIndex = json["currentIndex"] as? Int,
              let entries = json["sources"] as? [[String: Any]], !entries.isEmpty else { return nil }
        var sources: [RadioSourceInfo] = []
        for entry in entries {
            guard let url = entry["url"] as? String, !url.isEmpty else { return nil }
            sources.append(RadioSourceInfo(
                url: url,
                id: nonEmpty(entry["id"]),
                title: nonEmpty(entry["title"]),
                artwork: nonEmpty(entry["artwork"])
            ))
        }
        return RestoredPlayer(sources: sources, currentIndex: currentIndex)
    }

    private static func nonEmpty(_ value: Any?) -> String? {
        guard let text = value as? String, !text.isEmpty else { return nil }
        return text
    }
}

struct ExampleRestoreProvider: RadioPlayerRestoreProvider {
    func restore() -> RestoredPlayer? { RestoreStore.read() }
}
