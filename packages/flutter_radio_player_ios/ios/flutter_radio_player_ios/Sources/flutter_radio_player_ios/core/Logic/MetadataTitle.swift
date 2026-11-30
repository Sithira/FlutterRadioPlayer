import AVFoundation

let titleMetadataIdentifiers: [AVMetadataIdentifier] = [.icyMetadataStreamTitle]

func streamTitle(identifier: AVMetadataIdentifier?, value: String?) -> String? {
    guard let identifier, titleMetadataIdentifiers.contains(identifier) else { return nil }
    guard let title = value?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty else { return nil }
    return title
}
