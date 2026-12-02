# Migration Guide

## Migrating from 4.x to 5.0

5.0 replaces the 4.x API. There is no compatibility layer and nothing is deprecated; the old names are gone. Most of the work is mechanical: change how you start the player, replace the three streams with one state, delete `dispose()`. The behaviour changes further down are worth reading even if your code compiles, because several of them change what the user hears.

Sections: [first steps](#1-first-steps) · [build requirements](#2-build-requirements) · [packages](#3-packages) · [API changes](#4-api-changes) · [behaviour changes](#5-behaviour-changes) · [new in 5.0](#6-new-in-50) · [platform notes](#7-platform-notes) · [cars](#8-cars) · [full example](#9-full-before-and-after-example) · [troubleshooting](#10-troubleshooting)

### 1. First steps

If you are on a version older than 4.2, update to 4.2 first. 4.2 added `FlutterRadioPlayer.instance`, `state` and `stateStream`, and those keep their names and meaning in 5.0. An app that already uses them needs far fewer changes, and you can do that step with the old API still working next to them.

Then the order of work for 5.0:

1. Raise the build requirements ([section 2](#2-build-requirements)) and bump the packages ([section 3](#3-packages)).
2. Fix compile errors with the table in [section 4](#4-api-changes).
3. Go through [section 5](#5-behaviour-changes). Code that compiles can still behave differently.
4. Run the app on both platforms, with a real stream, a screen lock and a notification.

### 2. Build requirements

| | 4.x | 5.0 |
|---|---|---|
| Flutter / Dart | 3.3 / 3.4 | 3.44 / 3.12 |
| Android minSdk | 21 | 24 |
| Android Java | 21 | 17 |
| Android compileSdk | 36 | 36 |
| Media3 | 1.10.0 | 1.11.1, pinned to that exact version |
| iOS | 14 | 15 |
| Permissions merged by the plugin | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | the same, plus `WAKE_LOCK` |

On Android, the plugin's build file no longer applies the Kotlin Gradle Plugin and has no `buildscript`. It builds in apps that use Flutter's built-in Kotlin and in apps that still apply the Kotlin Gradle Plugin. Your app still needs `INTERNET` in its own manifest; the plugin does not add it.

On iOS, raise `IPHONEOS_DEPLOYMENT_TARGET` to 15.0, and `platform :ios, '15.0'` in the Podfile if you use CocoaPods. Apps created with Flutter 3.44 or earlier have an older target. The plugin works with Swift Package Manager and with CocoaPods.

The Android Gradle Plugin, Gradle and Kotlin versions are the ones your Flutter version expects of an app; 5.0 adds no requirement of its own beyond Java 17.

### 3. Packages

Update `flutter_radio_player` and let it pull the rest. The four packages are released together, and a mix of versions does not work:

```yaml
dependencies:
  flutter_radio_player: ^5.0.0
```

If you depend on `flutter_radio_player_platform_interface` directly, for example to write your own platform implementation, move it to 5.0 as well. The platform interface changed completely (see below). Remove any `dependency_overrides` for the four packages that were pinning older versions.

### 4. API changes

Everything that was removed or renamed in the public Dart API:

| 4.x | 5.0 |
|---|---|
| `FlutterRadioPlayer()` | `FlutterRadioPlayer.instance`. There is no public constructor. |
| `initialize(sources, playWhenReady: true)` | `setSources(sources, autoPlay: true)`. Also takes `initialIndex`. |
| `jumpToSourceAtIndex(i)` | `play(index: i)` |
| `nextSource()`, `previousSource()` | `next()`, `previous()` |
| `dispose()` | Removed. Delete the call. `stop()` ends playback; `setSources([])` also clears the list. |
| `getVolume()` | `state.volume` |
| `isPlayingStream` | `state.isPlaying` |
| `nowPlayingStream` | `state.nowPlaying` |
| `volumeStream` | `state.volume` |
| `VolumeInfo` (`volume`, `isMuted`) | Removed. Mute is `setVolume(0)`. |
| `play()`, `pause()`, `playOrPause()`, `setVolume(v)` | Same names. See the behaviour changes. |
| `state`, `stateStream` | Same names. `state` is now up to date when a command's future completes. |
| `RadioSource(url, title, artwork)` | Same, with `id` (defaults to `url`) and `headers` added. |
| `NowPlayingInfo(title)` with `String? title` | `NowPlayingInfo(title: ...)`, `title` is `String` and required, plus `artist` and `song` getters. |
| `RadioPlayerState(currentSource: ...)` | `RadioPlayerState(sources: ...)`. `currentSource` is a getter on `sources[currentIndex]`, so hand-built states in tests pass `sources` and `currentIndex` instead. |
| `RadioPlayerState` default volume `0.5` | `1.0` |
| `PlaybackStatus`, `RadioPlayerError`, `RadioPlayerErrorCode` | Unchanged. The codes that 4.x reserved are now emitted. |
| (none) | `stop()`, `setOptions(RadioPlayerOptions)`, `RadioPlayerBuilder`, `state.sources`, `state.isPlaying`, `state.isLoading`, `state.isReconnecting`, `FakeRadioPlayer` |
| `FlutterRadioPlayerPlatform` (`initialize`, `play()`, `pause()`, `playOrPause()`, `setVolume`, `getVolume`, `nextSource`, `previousSource`, `jumpToSourceAtIndex`, `dispose`, the three streams and the synchronous `state`) | Replaced. Every command returns the `RadioPlayerState` after it was applied, and `stateStream` is the only stream. Only matters if you implement the interface yourself. |

The same changes, as code. Create the player once, start it with `setSources`:

```diff
-final player = FlutterRadioPlayer();
-await player.initialize(sources, playWhenReady: true);
+final player = FlutterRadioPlayer.instance;
+await player.setSources(sources, autoPlay: true);
```

Skipping and jumping:

```diff
-await player.nextSource();
-await player.previousSource();
-await player.jumpToSourceAtIndex(2);
+await player.next();
+await player.previous();
+await player.play(index: 2);
```

Reading volume and playback state synchronously:

```diff
-final volume = await player.getVolume();
+final volume = player.state.volume;
-final playing = player.state.status == PlaybackStatus.playing;
+final playing = player.state.isPlaying;
```

Streams become the state. In widgets, `RadioPlayerBuilder` replaces the three `StreamBuilder`s:

```diff
-StreamBuilder<NowPlayingInfo>(
-  stream: player.nowPlayingStream,
-  builder: (context, snapshot) => Text(snapshot.data?.title ?? ''),
-)
+RadioPlayerBuilder(
+  builder: (context, state) => Text(state.nowPlaying?.title ?? ''),
+)
```

Outside widgets, listen to `stateStream`, which replays the current state to a new listener:

```diff
-player.isPlayingStream.listen((isPlaying) => print(isPlaying));
-player.volumeStream.listen((info) => print(info.volume));
+player.stateStream.listen((state) => print('${state.isPlaying} ${state.volume}'));
```

Removing `dispose()`. Delete the call; there is nothing to release. If your widget's `dispose()` called it to stop the radio, decide whether you want that: in 4.x the call killed background playback too.

```diff
 @override
 void dispose() {
-  player.dispose();
   super.dispose();
 }
```

Tests. Mocking the platform interface or the method channel is replaced by the fake:

```dart
import 'package:flutter_radio_player/testing.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('starts silent', (tester) async {
    final fake = FakeRadioPlayer.install();
    expect(fake.state.sources, isEmpty);
  });
}
```

### 5. Behaviour changes

These compile unchanged and behave differently. Each is written as "if you relied on this, do that".

**The default volume is 1.0, not 0.5.** On Android, 4.x also reset the volume to 0.5 on every `initialize`; `setSources` never changes it. Volume is the player's volume, kept for the life of the process and shared by every engine. If you want a quieter start, call `setVolume(0.5)` once at startup.

**`next()` and `previous()` wrap around.** They do so by default (`RadioPlayerOptions.wrapAround` is `true`), and the lock screen and notification buttons follow. If you want them to stop at the ends, set `wrapAround: false`; they then do nothing at the ends and the matching button is disabled.

**`next()` and `previous()` keep the play state.** If the radio is playing it continues on the new station; if it is paused it stays paused on the new station. On iOS, 4.x started playback on every switch. If you relied on that, follow the call with `play()`, or use `play(index:)`.

**`play(index:)` always plays.** `jumpToSourceAtIndex` on Android kept the play state, so a paused player stayed paused on the new station. To pick a station without playing it, use `setSources(list, initialIndex: i)`. An index outside the list throws a `RangeError` (4.x ignored it on iOS and did not check it on Android).

**`setSources` does not connect.** `initialize` opened the stream at once, so the first play was fast and a notification showed up before anyone pressed play. `setSources` opens nothing until playback is requested, and there is no notification or lock screen entry before that. If you want the old start-immediately behaviour, pass `autoPlay: true`.

**`setSources` does not interrupt a station that is playing.** A second `initialize` restarted or stopped the stream. Now, if the playing station is still in the list (matched by `RadioSource.id`) and its `url` and `headers` did not change, nothing is touched, and `currentIndex` follows it. That makes it safe to call at startup, on every Activity recreation and after a hot restart. If you relied on `initialize` to restart a station, call `stop()` and then `play()`. Give stations whose URL changes (tokens, rotating hosts) an explicit `id`.

**A long pause resumes live.** After more than 30 seconds paused, `play()` reloads a live stream and resumes at the live position, instead of replaying what was buffered. The song title is cleared until the stream announces the next one. If you relied on resuming exactly where you paused, that no longer happens for live streams; there is no option for it.

**`playOrPause()` pauses while buffering.** It toggles on "playback requested" on both platforms. 4.x toggled on "audible", so a tap during buffering started playback again instead of pausing.

**`isPlaying` is true while loading.** On both platforms. On Android, 4.x's `isPlayingStream` was `false` while buffering. If a spinner replaced your play icon while loading, check `state.isLoading`. For "sound is coming out", use `state.status == PlaybackStatus.playing`.

**Calls with no sources do nothing.** `play`, `pause`, `playOrPause`, `stop`, `next` and `previous` are silent no-ops until you set sources. 4.2 logged a warning for these. You can wire buttons to them before the list has loaded, and you do not need to guard them.

**A bad URL is an error in state, not a silent return.** A source whose URL is not an absolute `http` or `https` URL puts `invalidSource` in `state.error` when it is played, on both platforms. Nothing throws, and the other stations stay usable.

**Volume is clamped.** `setVolume(1.5)` sets 1.0. `setVolume(double.nan)` throws an `ArgumentError`.

**`nowPlaying` is the song title only.** It is `null` until the stream sends a title for the current station. On Android, 4.x emitted the station's own title there first. If you display a fallback, write it yourself: `state.nowPlaying?.title ?? state.currentSource?.title`.

**The lock screen and notification follow the song title.** The first line is the latest title from the stream, with the station name below it. On Android, 4.x kept showing the station name. On iOS, the title is taken only from the server's ICY `StreamTitle` field now; 4.x took the first string it found, which could be a `StreamUrl`.

**The player reconnects.** 4.x reported errors and never retried. A dropped live stream or a failed connection now keeps retrying for five minutes (`RadioPlayerOptions.reconnect`), and `state.isReconnecting` is true meanwhile. A source with a known length stops at its end instead of retrying. If your code showed an error as soon as `state.error` was set, check `isReconnecting` first, or the error will flash during every short outage. Set `reconnect: ReconnectPolicy.none` for the 4.x behaviour. All `RadioPlayerErrorCode` values can occur now, not just `invalidSource`, `network` and `unknown`.

**`state` is current after every command.** `await player.play()` returns after the native player applied the command, and `player.state` already shows the result. Code that waited on `stateStream` to see the effect of a call keeps working, but no longer needs to.

### 6. New in 5.0

- `RadioPlayerBuilder`, and the player itself as a `ValueListenable<RadioPlayerState>` that works with `ValueListenableBuilder` and `ListenableBuilder`.
- `state.sources`, so the list is read from the player and you do not keep a second copy.
- `stop()`, which turns the radio off and removes the notification and lock screen entry.
- Errors with all their codes, and automatic reconnecting.
- `RadioSource.headers`, for streams that need a token or a user agent.
- `setOptions(RadioPlayerOptions(...))`: `wrapAround`, the reconnect budget, `stopOnTaskRemoved`, `notificationIcon`, and the iOS `allowUnsupportedHeaders` and `longFormAudio`.
- `FakeRadioPlayer` for widget tests.
- Android Auto and CarPlay support, off until you set it up ([section 8](#8-cars)).
- A native API for host code, in Kotlin and Swift. See "Calling the player from native code" in the README.

### 7. Platform notes

**Android: task removal.** Swiping the app out of recents stops playback, as before. `AndroidOptions(stopOnTaskRemoved: false)` keeps it playing.

**Android: notification icon.** 4.x used the launcher icon, which many devices show as a white square. 5.0 ships a monochrome icon of its own. To use yours, pass its drawable name as `AndroidOptions.notificationIcon`. Because only a string refers to it, keep it from the resource shrinker with a `tools:keep` entry; the README shows how.

**Android: INTERNET.** The plugin does not add the `INTERNET` permission. Make sure it is in your main manifest, and not only in the debug and profile manifests that Flutter's template creates.

**Android 17.** Background audio is stricter. Start playback from something the user did or from a media control. If the system refuses to start the foreground service, `state.error` has the code `backgroundRestricted`.

**iOS: the audio session.** It is activated when playback is requested and deactivated on `stop()`, not at app launch. If another part of your app depended on the plugin having activated the session, activate it yourself.

**iOS: headers.** `RadioSource.headers` reaches the stream on iOS through Apple's documented keys, which carry `User-Agent` (iOS 16 and later) and `Cookie` only. Other headers are dropped unless you opt in with `IosOptions(allowUnsupportedHeaders: true)`, which uses a key Apple does not document. The README explains the trade-off.

**iOS: ICY titles.** Some Icecast servers behind nginx or openresty give no title on iOS. See "iOS notes" in the README for what it is and for the workaround.

### 8. Cars

4.x said it supported "watchOS, WearOS, CarPlay, and Android Auto". It did not, and the claim is gone. watchOS and Wear OS are still not supported.

5.0 adds Android Auto and CarPlay, both opt-in. Android Auto needs three entries in your manifest and a restore provider. CarPlay needs Apple's entitlement, a scene in `Info.plist`, a scene delegate and a restore provider. Nothing changes for an app that does not opt in. The README's "Cars" section has the full steps and the example app has working code for both.

### 9. Full before and after example

Before, on 4.2:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

class RadioPage extends StatefulWidget {
  const RadioPage({super.key});

  @override
  State<RadioPage> createState() => _RadioPageState();
}

class _RadioPageState extends State<RadioPage> {
  final _player = FlutterRadioPlayer();
  static const _stations = [
    RadioSource(url: 'https://example.com/chill.mp3', title: 'Chillout'),
    RadioSource(url: 'https://example.com/jazz.aac', title: 'Jazz FM'),
  ];

  @override
  void initState() {
    super.initState();
    _player.initialize(_stations, playWhenReady: true);
  }

  @override
  void dispose() {
    _player.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Column(
        children: [
          StreamBuilder<NowPlayingInfo>(
            stream: _player.nowPlayingStream,
            builder: (context, snapshot) =>
                Text(snapshot.data?.title ?? 'Nothing playing'),
          ),
          StreamBuilder<bool>(
            stream: _player.isPlayingStream,
            builder: (context, snapshot) => IconButton(
              icon: Icon(
                (snapshot.data ?? false) ? Icons.pause : Icons.play_arrow,
              ),
              onPressed: _player.playOrPause,
            ),
          ),
          StreamBuilder<VolumeInfo>(
            stream: _player.volumeStream,
            builder: (context, snapshot) => Slider(
              value: snapshot.data?.volume ?? 0.5,
              onChanged: _player.setVolume,
            ),
          ),
          for (var i = 0; i < _stations.length; i++)
            ListTile(
              title: Text(_stations[i].title ?? _stations[i].url),
              onTap: () => _player.jumpToSourceAtIndex(i),
            ),
        ],
      ),
    );
  }
}
```

After, on 5.0. The page has no state of its own, the player is started once, and the list comes from the player:

```dart
import 'package:flutter/material.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

final player = FlutterRadioPlayer.instance;

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  player.setSources(const [
    RadioSource(url: 'https://example.com/chill.mp3', title: 'Chillout'),
    RadioSource(url: 'https://example.com/jazz.aac', title: 'Jazz FM'),
  ], autoPlay: true);
  runApp(const MaterialApp(home: RadioPage()));
}

class RadioPage extends StatelessWidget {
  const RadioPage({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: RadioPlayerBuilder(
        builder: (context, state) => Column(
          children: [
            Text(state.nowPlaying?.title ?? 'Nothing playing'),
            IconButton(
              icon: Icon(state.isPlaying ? Icons.pause : Icons.play_arrow),
              onPressed: player.playOrPause,
            ),
            Slider(value: state.volume, onChanged: player.setVolume),
            for (final (index, source) in state.sources.indexed)
              ListTile(
                title: Text(source.title ?? source.url),
                onTap: () => player.play(index: index),
              ),
          ],
        ),
      ),
    );
  }
}
```

### 10. Troubleshooting

**"minSdkVersion 21 cannot be smaller than version 24 declared in library".** Raise `minSdk` in your app's Gradle file to 24 or higher.

**A Java version error on Android.** The plugin compiles for Java 17. Build with a JDK 17 or newer, and set `sourceCompatibility` and `targetCompatibility` to `JavaVersion.VERSION_17` (or higher) in your app if you configure them.

**Kotlin and Gradle plugin errors after updating.** The plugin works with built-in Kotlin switched on and off, so it should not be the cause. Look at what your Flutter version asks of an app (Android Gradle Plugin, Gradle and Kotlin versions); `flutter doctor` and the build output name the version that is too old. The example app builds on Flutter 3.50 with AGP 9.3.1, Gradle 9.5.0 and built-in Kotlin.

**Xcode cannot resolve `FlutterFramework`.** The iOS plugin's Swift package depends on it, and Flutter generates it under `ios/Flutter/ephemeral/` when it builds or runs `pub get`. Run `flutter pub get` or `flutter build ios --config-only`, then build in Xcode. If you would rather not use Swift Package Manager, `flutter config --no-enable-swift-package-manager` switches the app back to CocoaPods.

**iOS says the deployment target is too low.** Raise `IPHONEOS_DEPLOYMENT_TARGET` to 15.0 in the Xcode project and `platform :ios, '15.0'` in the Podfile.

**A station does not play on a real device, but plays in debug.** In a release build on Android, check that `INTERNET` is in the main manifest. If the stream uses `http://`, both platforms block it unless you allow it; the README's setup section has the Android network security config and the iOS App Transport Security exception.

**Playback stops when the iOS screen locks.** The Audio background mode is missing. See the README's iOS setup.

## Migrating from v3.x to v4.x

v4 is a full rewrite using a federated plugin architecture with Pigeon for type-safe platform channels.

### Installation

The package name is unchanged. Update your dependency:

```yaml
dependencies:
  flutter_radio_player: ^4.0.0
```

### Breaking Changes

#### 1. Typed sources (replaces raw maps)

```diff
- await player.initialize([
-   {"url": "https://example.com/stream", "title": "My Station"},
-   {"url": "https://example.com/stream2"},
- ], true);

+ await player.initialize([
+   const RadioSource(url: 'https://example.com/stream', title: 'My Station'),
+   const RadioSource(url: 'https://example.com/stream2'),
+ ], playWhenReady: true);
```

`RadioSource` supports three fields:

| Field     | Type      | Description                          |
|-----------|-----------|--------------------------------------|
| `url`     | `String`  | Stream URL (required)                |
| `title`   | `String?` | Display name for lock screen         |
| `artwork` | `String?` | Asset path or URL for album artwork  |

#### 2. Renamed stream getters

Stream getters are now simple properties instead of method calls:

```diff
- player.getPlaybackStream().listen((isPlaying) { ... });
+ player.isPlayingStream.listen((isPlaying) { ... });

- player.getNowPlayingStream().listen((title) { ... });
+ player.nowPlayingStream.listen((NowPlayingInfo info) {
+   print(info.title);
+ });

- player.getDeviceVolumeChangedStream().listen((volume) { ... });
+ player.volumeStream.listen((VolumeInfo vol) {
+   print('${vol.volume}, muted: ${vol.isMuted}');
+ });
```

> **Note:** `nowPlayingStream` now emits `NowPlayingInfo` objects instead of raw strings. `volumeStream` emits `VolumeInfo` objects with both volume level and mute state.

#### 3. Renamed methods

```diff
- await player.prevSource();
+ await player.previousSource();
```

#### 4. Volume return type

```diff
- double? volume = await player.getVolume(); // nullable
+ double volume = await player.getVolume();  // non-nullable
```

### New in v4

| Feature | Description |
|---------|-------------|
| `playOrPause()` | Toggle method that works on both Android and iOS |
| `dispose()` | Properly release native resources when done |
| Artwork URLs | `RadioSource.artwork` now accepts both asset paths and remote URLs |
| ICY metadata | Automatic extraction on both platforms via `nowPlayingStream` |

### Platform changes

#### iOS
- Minimum deployment target raised from 12.0 to **14.0**
- SwiftAudioEx dependency removed (now uses AVFoundation directly)
- Swift Package Manager supported alongside CocoaPods

#### Android
- kotlinx-serialization dependency removed
- Uses Media3/ExoPlayer for playback
- `compileSdk` 36, `minSdk` 21
