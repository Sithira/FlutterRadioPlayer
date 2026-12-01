# flutter_radio_player_platform_interface

The common platform interface of [`flutter_radio_player`](https://pub.dev/packages/flutter_radio_player). Use that package in your app; this one is not meant to be used directly.

It holds `FlutterRadioPlayerPlatform` and the shared types (`RadioSource`, `RadioPlayerState`, `PlaybackStatus`, `NowPlayingInfo`, `RadioPlayerError`, `RadioPlayerOptions` and friends) that the Android and iOS implementations and the app-facing package agree on.

To write another implementation, extend `FlutterRadioPlayerPlatform`: every command returns the `RadioPlayerState` after it was applied, and `stateStream` carries the changes.
