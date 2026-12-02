<p align="center">
  <img src="../flutter_radio_player_logo.png" alt="The Flutter Radio Player mascot: a friendly purple radio with an antenna" width="260">
</p>

<h1 align="center">Flutter Radio Player example</h1>

<p align="center">
  A small, real radio app built with <a href="https://pub.dev/packages/flutter_radio_player">flutter_radio_player</a>.<br>
  Use it to try the plugin in a minute, and to copy the host setup for Android Auto and CarPlay.
</p>

<table align="center">
  <tr>
    <td align="center"><img src="../packages/flutter_radio_player/screenshots/ios-player.png" alt="The example app on iOS" width="180"><br><sub>iOS</sub></td>
    <td align="center"><img src="../packages/flutter_radio_player/screenshots/android-player.png" alt="The example app on Android" width="180"><br><sub>Android</sub></td>
    <td align="center"><img src="../packages/flutter_radio_player/screenshots/carplay-stations.png" alt="The example's station list in CarPlay" width="300"><br><sub>CarPlay</sub></td>
  </tr>
</table>

## Run it

```bash
cd example
flutter pub get
flutter run
```

Pick any Android phone or emulator (API 24+) or iPhone or simulator (iOS 15+). The stations are real public streams, so you should hear music and see the song title within a few seconds.

## What to try

- **Tap a station.** The progress bar shows while it connects, then the live song title appears.
- **Lock the phone.** The station, the song and the controls are on the lock screen (iOS) and in the media notification (Android).
- **Turn on airplane mode for a moment.** The app shows *Reconnecting* and picks the stream up again when the network is back.
- **Pause for more than 30 seconds, then play.** It resumes at the live broadcast, not where you left off.
- **Hot restart or relaunch while it plays.** The music doesn't stop, and the UI finds the player where it was.
- **Connect a car.** See [Cars](#cars) below.

## Where things are

| What | Where |
|---|---|
| The Flutter app: station list, artwork, controls, volume, errors | [`lib/main.dart`](lib/main.dart) |
| Saving the station list so a car can start the radio from cold | [`lib/restore_store.dart`](lib/restore_store.dart) |
| Android host: restore provider and a native Kotlin player sample | [`android/app/src/main/kotlin/…/`](android/app/src/main/kotlin/me/sithiramunasinghe/flutter/flutter_radio_player_example/) |
| Android manifest with the Android Auto entries | [`android/app/src/main/AndroidManifest.xml`](android/app/src/main/AndroidManifest.xml) |
| iOS host: restore provider, asset artwork lookup, CarPlay scene | [`ios/Runner/AppDelegate.swift`](ios/Runner/AppDelegate.swift), [`CarPlaySceneDelegate.swift`](ios/Runner/CarPlaySceneDelegate.swift), [`RestoreStore.swift`](ios/Runner/RestoreStore.swift) |
| A native Swift player sample | [`ios/Runner/HostPlayerSample.swift`](ios/Runner/HostPlayerSample.swift) |
| Device tests | [`integration_test/`](integration_test/) |

## Cars

The example is set up for both cars, so it is a good place to see the whole flow before adding it to your own app.

- **Android Auto:** install the [Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu), turn on developer mode in the Android Auto app, enable *Unknown sources*, and start the head unit. The example shows up under media apps.
- **CarPlay:** run the example on an iOS simulator, then open *I/O → External Displays → CarPlay* in the Simulator menu. The simulator accepts the CarPlay entitlement without Apple's approval; a real device needs it granted.

Start the radio from the car with the phone app closed to see the cold-start restore at work. The full setup for your own app is in the main README under [Cars](../README.md#cars).

## Device tests

The `integration_test/` suites run against a local ICY test server, so they don't depend on any radio station being online:

```bash
cd example
flutter test integration_test/conformance_test.dart -d <device>
```

The other suites cover reconnecting, song titles, live resume and source handling. CI runs all of them on an Android emulator and an iOS simulator.
