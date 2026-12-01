# flutter_radio_player_ios

The iOS implementation of [`flutter_radio_player`](https://pub.dev/packages/flutter_radio_player). Use that package; this one is not meant to be used on its own.

It is [endorsed](https://flutter.dev/to/endorsed-federated-plugin), so it is included automatically when you depend on `flutter_radio_player`. You do not add it to your `pubspec.yaml`. Setup, usage and the CarPlay steps are in the [`flutter_radio_player` README](https://pub.dev/packages/flutter_radio_player).

It plays through AVFoundation (`AVPlayer`), reads ICY titles with `AVPlayerItemMetadataOutput`, and publishes the lock screen and CarPlay now-playing info through `MPNowPlayingInfoCenter` and `MPRemoteCommandCenter`. It also exposes `RadioPlayerCore`, a public Swift API for host code such as a CarPlay scene.

Requires iOS 15 or later. Swift Package Manager and CocoaPods are both supported.
