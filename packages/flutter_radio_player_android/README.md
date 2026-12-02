# flutter_radio_player_android

The Android implementation of [`flutter_radio_player`](https://pub.dev/packages/flutter_radio_player). Use that package; this one is not meant to be used on its own.

It is [endorsed](https://flutter.dev/to/endorsed-federated-plugin), so it is included automatically when you depend on `flutter_radio_player`. You do not add it to your `pubspec.yaml`. Setup, usage and the Android Auto steps are in the [`flutter_radio_player` README](https://pub.dev/packages/flutter_radio_player).

It plays with [AndroidX Media3](https://developer.android.com/media/media3) (ExoPlayer) in a `MediaLibraryService` that provides the media notification, background playback and Android Auto browsing. It also exposes `RadioPlayerClient`, a public Kotlin API for host code.

Requires minSdk 24 and Java 17.
