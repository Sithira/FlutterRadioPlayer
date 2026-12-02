import MediaPlayer

func nowPlayingInfo(for snapshot: RadioPlayerSnapshot, appName: String, artwork: MPMediaItemArtwork?) -> [String: Any]? {
    guard let source = snapshot.currentSource else { return nil }
    let station = source.title.flatMap { $0.isEmpty ? nil : $0 }
    let streamTitle = snapshot.status == .error ? nil : snapshot.nowPlayingTitle
    var info: [String: Any] = [
        MPMediaItemPropertyTitle: streamTitle ?? station ?? appName,
        MPMediaItemPropertyArtist: streamTitle == nil ? appName : station ?? appName,
        MPMediaItemPropertyMediaType: MPMediaType.anyAudio.rawValue,
        MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        MPNowPlayingInfoPropertyIsLiveStream: true,
        MPNowPlayingInfoPropertyPlaybackRate: snapshot.status == .playing ? 1.0 : 0.0,
    ]
    if let artwork { info[MPMediaItemPropertyArtwork] = artwork }
    return info
}
