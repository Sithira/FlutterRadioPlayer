<!-- Generated from the root README.md by tool/sync_readme.dart. Edit the root README and run the script. -->

<p align="center">
  <img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/flutter_radio_player_logo.png" alt="The Flutter Radio Player mascot: a friendly purple radio with an antenna" width="420">
</p>

<h1 align="center">Flutter Radio Player</h1>

<p align="center">
  <b>Internet radio for Flutter that just keeps playing.</b><br>
  Background audio, live song titles, lock screen and notification controls, reconnects on bad networks, and Android Auto and CarPlay, from one shared player.
</p>

<p align="center">
  <a href="https://pub.dev/packages/flutter_radio_player"><img src="https://img.shields.io/pub/v/flutter_radio_player" alt="Pub version"></a>
  <a href="https://pub.dev/packages/flutter_radio_player/score"><img src="https://img.shields.io/pub/points/flutter_radio_player" alt="Pub points"></a>
  <a href="https://pub.dev/packages/flutter_radio_player"><img src="https://img.shields.io/pub/likes/flutter_radio_player" alt="Pub likes"></a>
  <a href="https://github.com/Sithira/FlutterRadioPlayer/actions/workflows/ci.yml"><img src="https://github.com/Sithira/FlutterRadioPlayer/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <img src="https://img.shields.io/badge/platform-Android%20%7C%20iOS-6f42c1" alt="Platforms: Android and iOS">
  <a href="https://github.com/Sithira/FlutterRadioPlayer/blob/master/LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue" alt="MIT license"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#quick-start">Quick start</a> ·
  <a href="#set-up-your-app">Setup</a> ·
  <a href="#how-the-player-works">Guide</a> ·
  <a href="#cars">Android Auto &amp; CarPlay</a> ·
  <a href="#api-summary">API</a> ·
  <a href="https://github.com/Sithira/FlutterRadioPlayer/blob/master/MIGRATION.md">Upgrading from 4.x</a>
</p>

<table align="center">
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/ios-player.png" alt="The example app on iOS: a station list with a play button and the current song" width="180"><br><sub>iOS app</sub></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/ios-lock-screen.png" alt="The iOS lock screen showing the station, the song title and playback controls" width="180"><br><sub>iOS lock screen</sub></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/android-player.png" alt="The example app on Android: a station list with a play button and the current song" width="180"><br><sub>Android app</sub></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/android-notification.png" alt="The Android media notification showing the station, the song title and playback controls" width="180"><br><sub>Android notification</sub></td>
  </tr>
</table>

<table align="center">
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/carplay-now-playing.png" alt="CarPlay Now Playing screen with the station and song title" width="360"><br><sub>CarPlay</sub></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/android-auto-now-playing.png" alt="Android Auto Now Playing screen with the station and song title" width="360"><br><sub>Android Auto</sub></td>
  </tr>
</table>

## Why Flutter Radio Player

A general audio player can play a stream URL. A radio app needs the layer around it: the notification, the song title, what happens when the signal drops in a tunnel, what the car shows. That layer is the part this plugin gives you, built for live streams only.

| | |
|---|---|
| 📻 **Made for live radio** | Shoutcast, Icecast and HLS. Hand it a station list and call `play()`. |
| 🎵 **Song titles, everywhere** | The live `StreamTitle` from the stream shows up in your UI, on the lock screen and in the notification. No parsing on your side. |
| 🔁 **Survives bad networks** | A dropped stream reconnects on its own with backoff, and your UI knows it is reconnecting. A wrong URL fails right away instead of retrying forever. |
| ⏩ **Back to live after a pause** | Pause for more than 30 seconds and `play()` jumps to the live broadcast, not to stale audio from minutes ago. |
| 🚗 **Android Auto and CarPlay** | Both browse the same station list and control the same player. A driver can start the radio from the car with your app closed. |
| 🧩 **One player, no lifecycle bugs** | The player lives in native code. Rebuilds, hot restarts and relaunches don't stop it, and every Flutter engine shares it. Nothing to create, nothing to dispose. |
| 🧪 **Easy to test** | One immutable state object, a `RadioPlayerBuilder` widget, and a `FakeRadioPlayer` for widget tests. |
| 🛠️ **Native APIs included** | Kotlin and Swift APIs for host code that needs the player without Flutter, like a CarPlay scene. |

Under the hood it is Media3 on Android and AVFoundation on iOS, with type-safe channels generated by Pigeon. MIT licensed, free for commercial apps.

Need playlists of files, seeking, gapless playback or desktop and web? A general-purpose player such as [just_audio](https://pub.dev/packages/just_audio) is the better fit. This plugin does one thing: radio.

## Install

```bash
flutter pub add flutter_radio_player
```

You need Flutter 3.44 (Dart 3.12) or later, Android with minSdk 24 and Java 17, and iOS 15 or later. More on build requirements [further down](#build-requirements).

Before the first station plays you have to set up two things in the host app: the Android manifest and the iOS background mode. They take a few minutes; see [Set up your app](#set-up-your-app).

## Quick start

This is a complete app: a list of stations, a play/pause button, a progress bar while the stream connects, and the current song. The two stations are real public streams, so after the [setup](#set-up-your-app) you can paste it into `main.dart` and hear music.

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

final player = FlutterRadioPlayer.instance;

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  player.setSources(const [
    RadioSource(url: 'https://s2-webradio.antenne.de/chillout?icy=https', title: 'Chillout Antenne'),
    RadioSource(url: 'https://s2-webradio.antenne.de/80er-kulthits?icy=https', title: '80er Kulthits'),
  ]);
  runApp(const MaterialApp(home: Scaffold(body: SafeArea(child: RadioScreen()))));
}

class RadioScreen extends StatelessWidget {
  const RadioScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return RadioPlayerBuilder(
      builder: (context, state) => Column(
        children: [
          Text(state.nowPlaying?.title ?? state.currentSource?.title ?? ''),
          if (state.isLoading) const LinearProgressIndicator(),
          IconButton(
            icon: Icon(state.isPlaying ? Icons.pause : Icons.play_arrow),
            onPressed: player.playOrPause,
          ),
          for (final (index, source) in state.sources.indexed)
            ListTile(
              title: Text(source.title ?? source.url),
              selected: index == state.currentIndex,
              onTap: () => player.play(index: index),
            ),
        ],
      ),
    );
  }
}
```

The snippets import `package:flutter/material.dart`, which works on every supported Flutter version. From Flutter 3.47 the analyzer suggests `package:material_ui/material_ui.dart` instead; swap the import if you are on a recent Flutter.

With a single station you can drop the list and the `ListTile`s; the play button is all you need.

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> setUpRadio() => FlutterRadioPlayer.instance.setSources(const [
  RadioSource(url: 'https://example.com/live.mp3', title: 'My Radio'),
]);

class PlayButton extends StatelessWidget {
  const PlayButton({super.key});

  @override
  Widget build(BuildContext context) {
    return RadioPlayerBuilder(
      builder: (context, state) => IconButton(
        icon: Icon(state.isPlaying ? Icons.pause : Icons.play_arrow),
        onPressed: FlutterRadioPlayer.instance.playOrPause,
      ),
    );
  }
}
```

A few things you do not need, because the player handles them: a `StreamBuilder` with initial data, tracking the selected index yourself, keeping a second copy of the station list, a `dispose()` call, a guard on the buttons while the list is still empty, or an `await` between one call and the next. Commands run in the order you call them, awaited or not.

## Set up your app

### Android

Add the internet permission to `android/app/src/main/AndroidManifest.xml`. Flutter's app template declares it only for debug and profile builds, so a release build cannot reach any stream without it. The plugin does not add it for you.

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

The plugin's own manifest merges these into your app, and you do not have to declare them:

- `WAKE_LOCK`, to keep the CPU awake while a stream is playing
- `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, for the playback service that owns the media notification

You do not need to ask for `POST_NOTIFICATIONS` on Android 13 and later for the player: notifications that belong to a media session are exempt from that runtime permission.

If a station streams over plain `http://`, Android blocks it by default. Allow it for the stations' hosts only, with a network security config. Create `android/app/src/main/res/xml/network_security_config.xml`:

```xml
<network-security-config>
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="true">your-stream-host.example.com</domain>
    </domain-config>
</network-security-config>
```

and reference it from `<application>`:

```xml
<application
    android:networkSecurityConfig="@xml/network_security_config"
    ...>
```

(`android:usesCleartextTraffic="true"` also works, and allows every host. The example app uses it because it plays a few `http` stations.)

### iOS

Turn on the audio background mode, or the stream stops when the app goes to the background or the screen locks. In Xcode, select the Runner target, open Signing & Capabilities, add Background Modes and tick "Audio, AirPlay, and Picture in Picture". That adds this to `Info.plist`:

```xml
<key>UIBackgroundModes</key>
<array>
    <string>audio</string>
</array>
```

If a station streams over plain `http://`, iOS blocks it unless you allow it in `Info.plist`. Prefer an exception for the station's domain over turning App Transport Security off. The blunt version, for development:

```xml
<key>NSAppTransportSecurity</key>
<dict>
    <key>NSAllowsArbitraryLoads</key>
    <true/>
</dict>
```

The plugin supports Swift Package Manager and CocoaPods. If your app targets an iOS version below 15, raise the deployment target (`IPHONEOS_DEPLOYMENT_TARGET`, and `platform :ios` in the Podfile if you use CocoaPods).

Two App Store review rules apply to radio apps. Guideline 2.5.4 says an app may not play silent audio to keep itself running; the plugin does not, and your app should not either. Guideline 5.2.3 says you need the rights to stream the stations you offer. Review can ask you to show that.

## How the player works

### One player for the whole app

`FlutterRadioPlayer.instance` is the only player there is. It lives in the native process, not in your Dart isolate, and every Flutter engine in the app (the main one, a second one for an add-to-app screen) talks to the same player and sees the same state. There is nothing to construct and nothing to dispose.

That has some consequences worth knowing:

- Call `stop()` to turn the radio off. Do not look for a `dispose()`: widgets come and go while the music keeps playing, so a widget has no business ending it.
- `setSources` is safe to call on every app start. When the app is relaunched while a station is playing in the background, or after a hot restart, your startup code runs again and finds the player still going. If the station that is playing is still in the list, `setSources` leaves it alone.
- A command from one engine acts on the shared player. `stop()` from a second engine stops what the first engine started.
- On Android the player lives in a service. When nothing is playing and no engine is attached, the service ends, and the next command creates a fresh player with no sources, full volume and default options.

### Reading the state

`player.state` is a `RadioPlayerState`:

| Field | Meaning |
|---|---|
| `status` | A `PlaybackStatus`, see below |
| `sources` | The station list the native player holds |
| `currentIndex` | Index of the current station in `sources`, `null` when there are none |
| `currentSource` | `sources[currentIndex]`, or `null` |
| `nowPlaying` | A `NowPlayingInfo` with the song title from the stream, `null` until the stream sends one |
| `volume` | Player volume from 0.0 to 1.0 |
| `error` | The current station's `RadioPlayerError` while it is retrying or after it gave up |
| `isPlaying`, `isLoading`, `isReconnecting` | Shortcuts, explained below |

The status is one of five values:

| `PlaybackStatus` | |
|---|---|
| `idle` | There are no sources. |
| `loading` | You asked for playback and nothing is audible yet: connecting, buffering, stalled, or reconnecting. |
| `playing` | Audio is coming out. |
| `paused` | Sources are set and playback is not requested: never started, paused, stopped, or held back by the system (a phone call, another app's audio). |
| `error` | Playback failed and the player is not retrying. `play()` tries again. |

`state.isPlaying` is `true` for both `playing` and `loading`. That is deliberate: it answers "has playback been requested", which is what a play/pause button wants. If the button followed `status == playing`, it would flip to the play icon while the stream is still connecting, and a tap would then pause something the user just started. Use `state.status == PlaybackStatus.playing` when you need to know whether sound is coming out right now.

The player is a `ValueListenable<RadioPlayerState>`, so every widget that takes a listenable works with it:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

final player = FlutterRadioPlayer.instance;

Widget titleWithValueListenableBuilder() {
  return ValueListenableBuilder<RadioPlayerState>(
    valueListenable: player,
    builder: (context, state, _) => Text(state.nowPlaying?.title ?? ''),
  );
}

Widget statusWithListenableBuilder() {
  return ListenableBuilder(
    listenable: player,
    builder: (context, _) => Text(player.state.status.name),
  );
}
```

`RadioPlayerBuilder` is the same thing with a friendlier signature, and an optional `buildWhen` if you only care about part of the state:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

Widget songTitle() {
  return RadioPlayerBuilder(
    buildWhen: (previous, current) => previous.nowPlaying != current.nowPlaying,
    builder: (context, state) => Text(state.nowPlaying?.title ?? ''),
  );
}
```

For state managers, `stateStream` emits the current state to every new listener and then each change, and never two equal states in a row. Wrap it in a Riverpod `StreamProvider` or a Bloc, or hand the player itself to Provider's `ValueListenableProvider`. With a plain `StreamBuilder`, give it `initialData: player.state`, because the first stream event arrives after the first frame:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

final player = FlutterRadioPlayer.instance;

Widget statusFromStream() {
  return StreamBuilder<RadioPlayerState>(
    stream: player.stateStream,
    initialData: player.state,
    builder: (context, snapshot) => Text(snapshot.requireData.status.name),
  );
}
```

### Commands

```dart
import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> controls() async {
  final player = FlutterRadioPlayer.instance;

  await player.play();
  await player.pause();
  await player.playOrPause();
  await player.stop();

  await player.next();
  await player.previous();
  await player.play(index: 2);

  await player.setVolume(0.5);
}
```

Every command's future completes after the native player applied it, and `player.state` already reflects the result by then. Playback problems never throw; they show up in `state`. Only invalid arguments throw: `play(index:)` and `setSources(initialIndex:)` throw a `RangeError` for an index outside the list, and `setVolume` throws an `ArgumentError` for `double.nan`.

A few details:

- With no sources, `play`, `pause`, `playOrPause`, `stop`, `next` and `previous` do nothing. You can wire buttons straight to them before the list exists.
- `play()` starts the current station, connecting if needed, at the live position. `play(index: i)` makes station `i` current and plays it.
- `next()` and `previous()` keep the play state: if radio is playing it continues on the new station, if it is paused it stays paused on the new station. They wrap around at the ends of the list unless you set `wrapAround: false`. To select a station without playing it, call `setSources(list, initialIndex: i)`.
- `pause()` keeps the notification and lock screen controls. `stop()` turns the radio off: it closes the stream and removes the notification and lock screen info. It keeps the station list, the current station, the volume and the options, and `play()` starts again.
- `setVolume` changes the player's volume, not the device volume. It is clamped to 0.0 to 1.0, and it is shared by every engine.

## Stations

```dart
import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> loadStations() {
  return FlutterRadioPlayer.instance.setSources(
    const [
      RadioSource(url: 'https://example.com/chill.mp3', title: 'Chillout'),
      RadioSource(
        url: 'https://example.com/jazz.aac',
        title: 'Jazz FM',
        artwork: 'assets/jazz.png',
      ),
      RadioSource(
        id: 'rock',
        url: 'https://example.com/rock.mp3',
        title: 'Rock Radio',
        artwork: 'https://example.com/rock.png',
      ),
    ],
    initialIndex: 1,
    autoPlay: false,
  );
}
```

A `RadioSource` has a `url`, an optional `title` and `artwork` (an `http(s)` URL or a Flutter asset path), optional `headers`, and an `id` that defaults to the URL. The title is what the lock screen and notification show. `url` is not checked in Dart: a URL that is not an absolute `http` or `https` URL gives an `invalidSource` error when that station is played, and the other stations stay usable. One bad row from your backend does not reject the whole list.

`setSources` replaces the list, and it follows rules that make it safe to call at any time:

- It opens no connection. Nothing connects, and no notification or lock screen entry appears, until the first request to play (or `autoPlay: true`).
- If a station is playing and still in the new list, it keeps playing, and `currentIndex` follows it to its new position. Stations are matched by `id`. If the station's `url` and `headers` are unchanged, the stream is not touched at all; a new `title` or `artwork` updates the lock screen in place.
- Otherwise the first station, or `initialIndex` if you gave one, becomes current and the old stream is closed. `autoPlay: true` then plays it.
- Passing `initialIndex` always selects that station, even if something else was playing.
- An empty list stops playback and leaves the player `idle`. Volume and options are not changed.

Give stations an explicit `id` when the URL can change (a rotating stream URL, a token in the query) so the player can still recognise the one that is playing.

### The song title

`state.nowPlaying` carries the title the stream announces. It is `null` until the stream sends one for the current station, and it is never the station's name. `NowPlayingInfo.title` is the raw string; `artist` and `song` split it at the first `" - "` and are `null` when it does not have that shape, since stations format titles as they like.

The title comes only from the server's ICY `StreamTitle` field, on both platforms. Titles in HLS ID3 tags and the ICY `StreamUrl` field are ignored. The same title goes to the lock screen and the media notification, with the station name as the artist line (the app name when a station has no title). Streams with no title show the station name on the first line and the app name on the second.

### Headers

`RadioSource.headers` are sent with the stream request, for streams that need a token or a custom user agent. Headers and cookies follow redirects and reach the HLS playlists and segments, with these exceptions:

- Android drops `Authorization` when a redirect goes to another host.
- iOS sends only `User-Agent` and `Cookie`, as covered under [iOS notes](#ios-notes), and drops `Cookie` after a redirect to another host.

Header values live only in memory: they are not part of the media session or the lock screen info.

## Options, errors and reconnecting

```dart
import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> configure() {
  return FlutterRadioPlayer.instance.setOptions(
    const RadioPlayerOptions(
      wrapAround: true,
      reconnect: ReconnectPolicy(giveUpAfter: Duration(minutes: 2)),
      android: AndroidOptions(
        stopOnTaskRemoved: false,
        notificationIcon: 'ic_stat_radio',
      ),
      ios: IosOptions(longFormAudio: true),
    ),
  );
}
```

`setOptions` replaces all options at once and takes effect immediately, so pass the complete set. The options belong to the player, and a fresh player (see "One player for the whole app") starts with the defaults: call `setOptions` on every start, next to `setSources`.

| Option | Default | What it does |
|---|---|---|
| `wrapAround` | `true` | `next` and `previous` wrap at the ends of the list. When `false` they do nothing there, and the lock screen or notification button is disabled at that end. With fewer than two stations both buttons are disabled either way. |
| `reconnect` | `ReconnectPolicy()`, five minutes | How long to keep reconnecting after a stream fails. `ReconnectPolicy.none` never reconnects. |
| `android.stopOnTaskRemoved` | `true` | Whether swiping the app out of recents stops playback. |
| `android.notificationIcon` | the plugin's icon | Resource name of the notification's small icon. |
| `ios.allowUnsupportedHeaders` | `false` | See [iOS notes](#ios-notes). |
| `ios.longFormAudio` | `false` | See [iOS notes](#ios-notes). |

### When the stream fails

If a live stream drops or cannot be opened, the player tries again by itself: first after one second, then at doubling intervals up to thirty seconds, until `giveUpAfter` has passed since the failure (Android caps this at nine minutes). While it retries, `status` is `loading` and `state.error` stays set, so `state.isReconnecting` is `true`. A reconnect keeps the current song title. If it gives up, `status` becomes `error` and `play()` tries again.

Not every failure is worth retrying. These are, because the next attempt might work: `network`, `timeout`, `unknown`, and an `httpStatus` in the 5xx range. These are not, and set `status` to `error` straight away: `invalidSource`, `unsupportedFormat`, `backgroundRestricted`, and an `httpStatus` in the 4xx range (the URL is wrong, or the server says no). `pause()`, `stop()` or a change of station cancels a reconnect, and `error` clears when audio becomes audible and on any of those commands.

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

Widget errorLine() {
  return RadioPlayerBuilder(
    builder: (context, state) {
      final error = state.error;
      if (error == null) return const SizedBox.shrink();
      final prefix = state.isReconnecting ? 'Reconnecting' : error.code.name;
      return Text('$prefix: ${error.message}');
    },
  );
}
```

`error.message` is for diagnostics, not for showing to users. Branch on `error.code` for user-facing text.

A source with a known length (a file, or an HLS playlist that has ended) is not live, so it does not reconnect: it stops at its end, paused on the same station, with no error.

### Resuming a live stream

If you pause a live station and come back after more than 30 seconds, `play()` reloads the stream and resumes at the live position instead of replaying audio that was buffered minutes ago. The song title is cleared until the stream announces the next one. A pause of 30 seconds or less continues from the buffer. The threshold is fixed. The same applies when playback resumes after an interruption such as a phone call.

## Testing

`FakeRadioPlayer` replaces the native player in widget tests. Install it at the start of each test, then drive the state yourself:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_radio_player/testing.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('shows the song and plays on tap', (tester) async {
    final fake = FakeRadioPlayer.install();
    await FlutterRadioPlayer.instance.setSources(const [
      RadioSource(url: 'https://example.com/live.mp3', title: 'My Radio'),
    ]);

    await tester.pumpWidget(
      MaterialApp(
        home: RadioPlayerBuilder(
          builder: (context, state) => TextButton(
            onPressed: FlutterRadioPlayer.instance.playOrPause,
            child: Text(state.nowPlaying?.title ?? 'no song'),
          ),
        ),
      ),
    );
    expect(find.text('no song'), findsOneWidget);

    fake.state = fake.state.copyWith(
      nowPlaying: const NowPlayingInfo(title: 'Miles Davis - So What'),
    );
    await tester.pump();
    expect(find.text('Miles Davis - So What'), findsOneWidget);

    await tester.tap(find.byType(TextButton));
    expect(fake.calls, contains('playOrPause'));
  });
}
```

The fake follows the same rules as the native players for `setSources`, `next`, `previous`, wrap-around and index checks. Its `play` goes straight to `playing`, with no `loading` step. `fake.calls` records the commands it received, and assigning `fake.state` pushes a state as if the native player had sent it.

## Platform notes

### Android notes

**Notification icon.** The media notification needs a small monochrome icon. The plugin ships a default. To use your own, put a drawable or mipmap in your app and pass its resource name, without the extension, as `AndroidOptions.notificationIcon`. A name the plugin cannot resolve falls back to the default; it never falls back to the launcher icon. Since your code refers to the drawable only by a string, the resource shrinker in release builds sees nothing using it and removes it. Keep it with a `res/raw/keep.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources xmlns:tools="http://schemas.android.com/tools"
    tools:keep="@drawable/ic_stat_radio" />
```

**Task removal.** By default, swiping the app out of recents stops playback and removes the notification. Set `AndroidOptions(stopOnTaskRemoved: false)` if the radio should keep playing after that.

**Background playback.** Playback runs in a `mediaPlayback` foreground service. Android 17 tightens when an app may start or hold audio from the background, and the failures it causes are silent. Start playback from something the user did, with the app visible, or from a media control (notification, headset, car). If the system refuses to start the foreground service, the player reports a `backgroundRestricted` error.

**Media buttons.** The playback service accepts media-button presses (play, pause, next, previous) from any app. That is how headsets and head units start playback, and the system gives no way to tell a headset from an app. Another app can therefore play, pause and skip your radio. It cannot change the station list or the options, and the stream URLs and headers do not appear in the media session.

### iOS notes

**Audio session.** The player activates the `.playback` audio session when playback is requested (`play`, `play(index:)`, `playOrPause`, `setSources(autoPlay: true)`, or Play on the lock screen), and deactivates it on `stop()` and `setSources([])`. Nothing is activated or published to the lock screen before the first request, so the app does not interrupt other audio just by starting.

**Headers.** Apple documents two ways to give `AVURLAsset` request headers: `AVURLAssetHTTPUserAgentKey` (iOS 16 and later) and `AVURLAssetHTTPCookiesKey`. By default, the plugin sends only `User-Agent` and `Cookie` from `RadioSource.headers`, through those keys, and drops every other header. A `User-Agent` set this way is used on every request, including redirects, playlists and segments. The cookies are scoped to the stream's host, so a `Cookie` header is dropped when a redirect leads to a different host. On iOS 15 the user-agent key does not exist, so a `User-Agent` header reaches the server only with the opt-in below.

If you need other headers, such as `Authorization` or a custom token, there is an opt-in:

```dart
import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> sendAllHeadersOnIos() async {
  final player = FlutterRadioPlayer.instance;
  await player.setOptions(
    const RadioPlayerOptions(ios: IosOptions(allowUnsupportedHeaders: true)),
  );
  await player.setSources(const [
    RadioSource(
      url: 'https://example.com/private.mp3',
      title: 'Members only',
      headers: {'Authorization': 'Bearer token'},
    ),
  ]);
}
```

With `allowUnsupportedHeaders: true`, every header is sent with every request, through `AVURLAssetHTTPHeaderFieldsKey`, including after redirects to another host. Apple says that key is not a supported API. It works on every iOS version we tried (16.4, 18.0 and 26.4 simulators), but a future iOS release can change it without notice. This is why it is off by default. Mind the cross-host case: with the opt-in on, an `Authorization` header follows a redirect to any host.

**ICY song titles.** The title is read from the server's ICY metadata. One kind of server gives no title on iOS: an Icecast server behind nginx or openresty that answers AVPlayer's opening `Range` request with `206 Partial Content` and no `icy-metaint` header (Radio Paradise and Frequence 3 behave like this). There is no metadata block for the player to read. The stream still plays, but `nowPlaying` stays `null`. Shoutcast v1 servers ignore the range request and work, and so do Icecast servers that do not sit behind such a proxy. This is a limitation of AVFoundation's URL loading, which we have not worked around. If you need the song for such a station, read it from the station's own status endpoint (for Icecast, `status-json.xsl`) and show it yourself.

**Long-form audio.** `IosOptions(longFormAudio: true)` activates the audio session with the long-form route sharing policy (`AVAudioSession.RouteSharingPolicy.longFormAudio`) instead of the default policy. Apple intends it for spoken-word and music apps that play for a long time: routes like AirPlay receivers and Bluetooth speakers that can buffer ahead are offered, and the system may ask the user to pick a route. It is off by default. What it changes for AirPlay in practice has not been verified with a receiver yet, so test it with your own hardware before relying on it.

## Cars

Android Auto and CarPlay work from the same player and the same station list, and they are both off until you set them up. Opening a car's station browser never starts audio, and nothing starts when a car connects.

What was tested: Android Auto in the Desktop Head Unit, on a Pixel 6 with Android 17 (list, browse, tap to play, next and previous, song title, start with the app closed); and CarPlay in the iOS Simulator's CarPlay window on iOS 26.2 (list, tap to play, Now Playing, next and previous, start with the phone UI closed). It has not been tried in a real car. watchOS and Wear OS are not supported.

<table>
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/android-auto-stations.png" alt="Android Auto showing the Stations list with station logos" width="320"></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/android-auto-now-playing.png" alt="Android Auto Now Playing screen with the station and song title" width="320"></td>
  </tr>
  <tr>
    <td align="center">Android Auto: stations</td>
    <td align="center">Android Auto: now playing</td>
  </tr>
  <tr>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/carplay-stations.png" alt="CarPlay showing the Stations list with station logos" width="320"></td>
    <td align="center"><img src="https://raw.githubusercontent.com/Sithira/FlutterRadioPlayer/master/packages/flutter_radio_player/screenshots/carplay-now-playing.png" alt="CarPlay Now Playing screen with the station and song title" width="320"></td>
  </tr>
  <tr>
    <td align="center">CarPlay: stations</td>
    <td align="center">CarPlay: now playing</td>
  </tr>
</table>

Some cars do not show artwork on Now Playing. The iOS Simulator's car is one of them.

### What a cold start needs

The head unit can start your app with no Flutter engine running and no Dart code executed: the user taps your app in the car with the phone in a pocket. The plugin stores nothing, so it does not know your stations then. You give them back through a restore provider, a small native class you register at startup that returns the station list and the current index from storage you own.

The example app's recipe: Dart listens to `stateStream` and writes the list and current index to a JSON file, and the restore provider on each platform reads that file. The Dart half:

```dart
import 'dart:convert';
import 'dart:io';

import 'package:flutter_radio_player/flutter_radio_player.dart';

Future<void> saveRestoreFile(String directory, RadioPlayerState state) async {
  final index = state.currentIndex;
  if (state.sources.isEmpty || index == null) return;
  final json = jsonEncode({
    'version': 1,
    'currentIndex': index,
    'sources': [
      for (final source in state.sources)
        {
          'id': source.id,
          'url': source.url,
          if (source.title != null) 'title': source.title,
          if (source.artwork != null) 'artwork': source.artwork,
        },
    ],
  });
  final target = File('$directory/radio_player_restore.json');
  final scratch = File('${target.path}.tmp');
  await scratch.writeAsString(json, flush: true);
  await scratch.rename(target.path);
}

void keepRestoreFileCurrent(String directory) {
  FlutterRadioPlayer.instance.stateStream.listen(
    (state) => saveRestoreFile(directory, state),
  );
}
```

Both native sides must find the same directory. The example asks the host app for it through a method channel (`frp_example_store`, answered in `MainActivity.kt` and `AppDelegate.swift`); Android uses the app's `filesDir` and iOS the Application Support directory. The example's `lib/restore_store.dart` is the full version, with write queuing and no duplicate writes.

Header values are left out of the file on purpose. Do not write them to disk in plain text. The flip side is that a station restored from the file has no headers, so a station that needs them will not play from a cold start. Keep secrets in the keychain or keystore and read them in your provider if you need that.

### Android Auto

1. Opt in, in the `<application>` element of your `AndroidManifest.xml`:

```xml
<meta-data
    android:name="me.sithiramunasinghe.flutter_radio_player.CAR_SUPPORT"
    android:value="true" />
<meta-data
    android:name="com.google.android.gms.car.application"
    android:resource="@xml/automotive_app_desc" />
<meta-data
    android:name="androidx.car.app.TintableAttributionIcon"
    android:resource="@drawable/ic_station" />
```

   The plugin ships `automotive_app_desc.xml` (it declares the app as a media app), so you do not write one. `TintableAttributionIcon` is a monochrome vector drawable of your own that Android Auto shows next to your app's name. Without these entries Android Auto does not list your app, and the service refuses every controller except your own app.

2. Register a restore provider in your `Application` class, and add the class to the manifest with `android:name`. This version reads the file written above. It is a trimmed copy of the example's `RestoreStore.kt`:

```kotlin
import android.app.Application
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayer
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
import org.json.JSONObject
import java.io.File

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RadioPlayer.setRestoreProvider { context ->
            val file = File(context.filesDir, "radio_player_restore.json")
            if (!file.isFile) return@setRestoreProvider null
            try {
                val json = JSONObject(file.readText())
                val entries = json.getJSONArray("sources")
                val sources = (0 until entries.length()).map { index ->
                    val entry = entries.getJSONObject(index)
                    RadioSourceInfo(
                        url = entry.getString("url"),
                        id = entry.optString("id").ifEmpty { null },
                        title = entry.optString("title").ifEmpty { null },
                        artwork = entry.optString("artwork").ifEmpty { null }?.let(::artworkUri),
                    )
                }
                if (sources.isEmpty()) null else RestoredPlayer(sources, json.getInt("currentIndex"))
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun artworkUri(artwork: String): String =
        if (artwork.startsWith("http://") || artwork.startsWith("https://")) {
            artwork
        } else {
            "asset:///flutter_assets/$artwork"
        }
}
```

   The provider runs on the main thread when the service starts, so it must return quickly from local data and never wait for the network. A Flutter asset path means nothing to native code, so the provider turns it into an `asset:///flutter_assets/...` URI. With no provider the list is empty and nothing plays (we have not checked that on Android Auto itself).

What you get: your app appears in Android Auto with a "Stations" list built from the player's sources, with their artwork. Tapping a station plays it. The media buttons on the head unit, next and previous, and the Now Playing title work; next and previous follow `wrapAround`. After a cold start, a Bluetooth headset's Play button resumes the radio, while switching the headset on does not start anything. Android Auto shows a search button; the plugin does not implement search, so it does nothing.

Only your own Flutter engines and, with the opt-in, cars can browse and control the player. Other apps cannot read the list, and Google Assistant voice commands are not supported.

To test it without a car, use Android Auto's Desktop Head Unit: turn on developer mode in the Android Auto settings on the phone, start the head unit server, and connect the DHU from the Android SDK to the phone over `adb`. Android's [DHU guide](https://developer.android.com/training/cars/testing/dhu) has the exact commands. Artwork from Flutter assets and from `http(s)` URLs both show in the list and on Now Playing; the screenshots above use `http(s)` logos.

### CarPlay

The plugin ships the bridge, a public Swift API on `RadioPlayerCore` that a CarPlay scene can use. You ship the rest: the scene delegate, the `Info.plist` scene entry and the entitlement. The plugin does not draw any CarPlay UI.

1. Request the CarPlay audio entitlement from Apple (the "CarPlay audio app" capability, `com.apple.developer.carplay-audio`). You need it to run on a device or in a car, and to ship to the App Store. In the iOS Simulator it is not checked, so you can build and test the scene without approval. Put it in your entitlements file:

```xml
<key>com.apple.developer.carplay-audio</key>
<true/>
```

2. Add the CarPlay scene to `Info.plist`, next to the window scene your Flutter app already uses. If you only add the CarPlay entry, the phone UI loses its scene delegate. The names must match your Swift class (here `CarPlaySceneDelegate`):

```xml
<key>UIApplicationSceneManifest</key>
<dict>
    <key>UIApplicationSupportsMultipleScenes</key>
    <false/>
    <key>UISceneConfigurations</key>
    <dict>
        <key>CPTemplateApplicationSceneSessionRoleApplication</key>
        <array>
            <dict>
                <key>UISceneClassName</key>
                <string>CPTemplateApplicationScene</string>
                <key>UISceneConfigurationName</key>
                <string>CarPlay</string>
                <key>UISceneDelegateClassName</key>
                <string>CarPlaySceneDelegate</string>
            </dict>
        </array>
        <key>UIWindowSceneSessionRoleApplication</key>
        <array>
            <dict>
                <key>UISceneClassName</key>
                <string>UIWindowScene</string>
                <key>UISceneConfigurationName</key>
                <string>flutter</string>
                <key>UISceneDelegateClassName</key>
                <string>FlutterSceneDelegate</string>
            </dict>
        </array>
    </dict>
</dict>
```

3. Register the restore provider, and a resolver for Flutter asset artwork, in `application(_:didFinishLaunchingWithOptions:)`, before the scene connects. The provider is the Swift twin of the Android one:

```swift
import Flutter
import UIKit
import flutter_radio_player_ios

struct MyRestoreProvider: RadioPlayerRestoreProvider {
    func restore() -> RestoredPlayer? {
        guard let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first,
              let data = try? Data(contentsOf: support.appendingPathComponent("radio_player_restore.json")),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let currentIndex = json["currentIndex"] as? Int,
              let entries = json["sources"] as? [[String: Any]], !entries.isEmpty else { return nil }
        var sources: [RadioSourceInfo] = []
        for entry in entries {
            guard let url = entry["url"] as? String, !url.isEmpty else { return nil }
            sources.append(RadioSourceInfo(
                url: url,
                id: entry["id"] as? String,
                title: entry["title"] as? String,
                artwork: entry["artwork"] as? String
            ))
        }
        return RestoredPlayer(sources: sources, currentIndex: currentIndex)
    }
}

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
    override func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        RadioPlayerCore.setRestoreProvider(MyRestoreProvider())
        RadioPlayerCore.setAssetPathResolver { asset in
            Bundle.main.path(forResource: FlutterDartProject.lookupKey(forAsset: asset), ofType: nil)
        }
        return super.application(application, didFinishLaunchingWithOptions: launchOptions)
    }

    func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
        GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    }
}
```

   The example's `RestoreStore.swift` does the same with a format version check and skips empty strings. An empty string is not a valid station URL, so `RestoreStore.swift` is the better starting point for production.

4. Write the scene delegate. This one lists the stations, plays the one you tap and opens Now Playing. The example's `CarPlaySceneDelegate.swift` adds station logos and the playing indicator on top of it:

```swift
import CarPlay
import UIKit
import flutter_radio_player_ios

@objc(CarPlaySceneDelegate)
@MainActor
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var interfaceController: CPInterfaceController?
    private var listTemplate: CPListTemplate?
    private var observation: RadioPlayerObservation?
    private var shownSources: [RadioSourceInfo] = []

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
        listTemplate = nil
        shownSources = []
        self.interfaceController = nil
    }

    private func render(_ snapshot: RadioPlayerSnapshot) {
        guard snapshot.sources != shownSources else { return }
        shownSources = snapshot.sources
        let items = snapshot.sources.indices.map { index -> CPListItem in
            let source = snapshot.sources[index]
            let item = CPListItem(text: source.title ?? source.url, detailText: URL(string: source.url)?.host)
            item.handler = { [weak self] _, completion in
                self?.select(index)
                completion()
            }
            return item
        }
        listTemplate?.updateSections([CPListSection(items: items)])
    }

    private func select(_ index: Int) {
        _ = try? RadioPlayerCore.acquire().play(at: index)
        guard let interfaceController, interfaceController.topTemplate !== CPNowPlayingTemplate.shared else { return }
        interfaceController.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
    }
}
```

   `restoreIfNeeded()` asks your provider once, and only if the player has no sources yet. It loads the list without playing. The now-playing info and the buttons on `CPNowPlayingTemplate` come from the same lock screen integration as the phone, so there is nothing more to wire up.

To test, run the app in the iOS Simulator and open I/O > External Displays > CarPlay in the Simulator's menu. The app shows up on the CarPlay screen. Testing in Apple's CarPlay Simulator or a real car needs the approved entitlement and has not been done.

## Calling the player from native code

If you are writing native UI yourself (a CarPlay scene, a home-screen widget, an Android Auto extension), you can drive the same player without Flutter. The commands and state match the Dart API, and the same rules apply: commands run in the order you send them, nothing throws except an invalid index, and every command reports the state after it was applied. The native types are the plugin's own (`RadioSourceInfo`, `RadioPlayerSnapshot` and so on), not the generated channel code.

Kotlin. Call everything on the main thread; listeners and callbacks arrive there too. `release()` detaches your client and leaves playback running:

```kotlin
import android.content.Context
import me.sithiramunasinghe.flutter.flutter_radio_player.core.RadioPlayerClient
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerCallback
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerListener
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerSnapshot
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo

class HostPlayer(context: Context, private val onStatus: (PlaybackStatus) -> Unit) {
    private val client = RadioPlayerClient(context)
    private val listener = RadioPlayerListener { snapshot: RadioPlayerSnapshot -> onStatus(snapshot.status) }
    private val ignoreResult = RadioPlayerCallback { _, _ -> }

    fun start(stations: List<RadioSourceInfo>) {
        client.addListener(listener)
        client.setSources(stations, 0, true, ignoreResult)
    }

    fun playOrPause() = client.playOrPause(ignoreResult)

    fun next() = client.next(ignoreResult)

    fun release() {
        client.removeListener(listener)
        client.release()
    }
}
```

Swift. `RadioPlayerCore` is main-actor isolated, and observers run on the main actor once per distinct snapshot. Commands return the new snapshot, which you can ignore:

```swift
import flutter_radio_player_ios

@MainActor
final class HostPlayer {
    private let core = RadioPlayerCore.acquire()
    private var observation: RadioPlayerObservation?

    func start(stations: [RadioSourceInfo], onStatus: @escaping (RadioPlaybackStatus) -> Void) throws {
        observation = core.observe { onStatus($0.status) }
        try core.setSources(stations, initialIndex: 0)
        try core.play(at: 0)
    }

    func pause() { core.pause() }

    func next() { core.next() }

    func stop() {
        observation?.invalidate()
        observation = nil
    }
}
```

The example app has working copies of both in `HostPlayerSample.kt` and `HostPlayerSample.swift`.

## API summary

`FlutterRadioPlayer.instance`:

| Member | |
|---|---|
| `setSources(sources, {initialIndex, autoPlay})` | Replaces the station list. |
| `setOptions(options)` | Replaces the options. |
| `play({index})`, `pause()`, `playOrPause()`, `stop()` | Transport. |
| `next()`, `previous()` | Keep the play state. |
| `setVolume(volume)` | Player volume, 0.0 to 1.0. |
| `state`, `value` | The latest `RadioPlayerState`. |
| `stateStream` | The state, then every change. |
| `addListener`, `removeListener` | The `ValueListenable` interface. |

Types: `RadioSource`, `RadioPlayerState`, `PlaybackStatus`, `NowPlayingInfo`, `RadioPlayerError`, `RadioPlayerErrorCode`, `RadioPlayerOptions`, `ReconnectPolicy`, `AndroidOptions`, `IosOptions`, and the `RadioPlayerBuilder` widget. `FakeRadioPlayer` is in `package:flutter_radio_player/testing.dart`.

`RadioPlayerErrorCode` values: `invalidSource`, `network`, `httpStatus`, `unsupportedFormat`, `backgroundRestricted`, `timeout`, `unknown`.

## Build requirements

| | |
|---|---|
| Flutter / Dart | 3.44 / 3.12 or later |
| Android | minSdk 24, Java 17, compileSdk 36; Media3 1.11.1, pinned by the plugin |
| iOS | 15 or later; Swift Package Manager and CocoaPods |

The plugin has no `buildscript` and does not apply the Kotlin Gradle Plugin, so it builds with Flutter's built-in Kotlin on or off. The Android Gradle Plugin, Gradle and Kotlin versions are the ones your Flutter version asks of an app. CI builds a freshly created app on Flutter 3.44 and the example app on Flutter 3.50 (AGP 9.3.1, Gradle 9.5.0), on both SwiftPM and CocoaPods for iOS. Other combinations are not tested.

## The example app

`example/` is a runnable app with a station list, the car setup for both platforms, the restore recipe, and the native host samples. Run it from there with `flutter run`. Its Dart code is in `example/lib/main.dart`; the Android host code is in `example/android/app/src/main/kotlin/`, and the iOS host code in `example/ios/Runner/`.

## Packages

This is a [federated plugin](https://docs.flutter.dev/packages-and-plugins/developing-packages#federated-plugins) in four packages that are released together. Depend on `flutter_radio_player`; the others come with it.

| Package | |
|---|---|
| [`flutter_radio_player`](https://github.com/Sithira/FlutterRadioPlayer/blob/master/packages/flutter_radio_player/) | App-facing API |
| [`flutter_radio_player_platform_interface`](https://github.com/Sithira/FlutterRadioPlayer/blob/master/packages/flutter_radio_player_platform_interface/) | Shared interface and models |
| [`flutter_radio_player_android`](https://github.com/Sithira/FlutterRadioPlayer/blob/master/packages/flutter_radio_player_android/) | Android implementation (Media3) |
| [`flutter_radio_player_ios`](https://github.com/Sithira/FlutterRadioPlayer/blob/master/packages/flutter_radio_player_ios/) | iOS implementation (AVFoundation) |

Platform channels are generated with [Pigeon](https://pub.dev/packages/pigeon).

## Upgrading from 4.x

See the [migration guide](https://github.com/Sithira/FlutterRadioPlayer/blob/master/MIGRATION.md).

## Support the plugin

If you find this plugin useful:

- Give it a star on [GitHub](https://github.com/Sithira/FlutterRadioPlayer)
- Leave a like on [pub.dev](https://pub.dev/packages/flutter_radio_player)
- Buy me a coffee via USDT-TR20: `TNuTkL1ZJGu2xntmtzHzSiH5YdVqUeAujr`

## Contributing

Contributions are welcome. Please open an issue first to discuss what you would like to change.

The README in `packages/flutter_radio_player/` is generated from this file, with links and images turned into absolute URLs for pub.dev. Edit this file, then run `dart tool/sync_readme.dart` from the repository root. CI fails when the copy is out of date.

## License

[MIT](https://github.com/Sithira/FlutterRadioPlayer/blob/master/LICENSE)
