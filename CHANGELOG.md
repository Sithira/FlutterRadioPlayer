# 5.0.0

The 5.0 API replaces the 4.x one. Read the [migration guide](https://github.com/Sithira/FlutterRadioPlayer/blob/master/MIGRATION.md#migrating-from-4x-to-50) before upgrading. All four packages are released at 5.0.0 and include everything from the 5.0.0-dev pre-releases.

### Breaking

* The API is rewritten, with no compatibility layer. The [migration guide](https://github.com/Sithira/FlutterRadioPlayer/blob/master/MIGRATION.md#migrating-from-4x-to-50) has a before and after for every change.
  * `FlutterRadioPlayer.instance` is the only way to get the player. The public constructor and `dispose()` are removed. There is one player per process, shared by every Flutter engine.
  * `initialize(sources, playWhenReady:)` becomes `setSources(sources, {initialIndex, autoPlay})`. `jumpToSourceAtIndex(i)` becomes `play(index: i)`. `nextSource()` and `previousSource()` become `next()` and `previous()`.
  * `isPlayingStream`, `nowPlayingStream`, `volumeStream`, `getVolume()` and `VolumeInfo` are removed. Use `state`, `stateStream`, or the player as a `ValueListenable<RadioPlayerState>`.
  * `RadioPlayerState` gains `sources`, `isPlaying`, `isLoading` and `isReconnecting`; `currentSource` is a getter and no longer a constructor parameter. `NowPlayingInfo.title` is non-null and gains `artist` and `song`.
* Behaviour changes, each explained in the migration guide:
  * The default volume is 1.0 (it was 0.5, and Android reset it on every `initialize`). Volume is clamped to 0.0-1.0.
  * `next()` and `previous()` wrap around by default and keep the play state (iOS no longer starts playback). `play(index:)` always plays and throws a `RangeError` for an index outside the list.
  * `setSources` opens no connection until playback is requested, and does not interrupt a playing station that is still in the list.
  * After more than 30 seconds paused, `play()` reloads a live stream and resumes live.
  * `playOrPause()` pauses while buffering, and `isPlaying` is true while loading on both platforms.
  * Calls with no sources do nothing, silently. A source with an invalid URL gives an `invalidSource` error when played.
  * `nowPlaying` is only the song title from the stream, never the station name.
  * Playback failures are retried for five minutes by default, and every `RadioPlayerErrorCode` can now occur.
* Requires Flutter 3.44 and Dart 3.12. Android needs minSdk 24 and Java 17; iOS needs iOS 15.

### Added

* `RadioPlayerBuilder`, and `FlutterRadioPlayer` as a `ValueListenable<RadioPlayerState>`.
* `stop()` and `setOptions(RadioPlayerOptions)`, with the options `wrapAround`, `reconnect` (`ReconnectPolicy`), `android.stopOnTaskRemoved`, `android.notificationIcon`, `ios.allowUnsupportedHeaders` and `ios.longFormAudio`.
* Reconnect with exponential backoff (1 s doubling to 30 s) for network, timeout, 5xx and unknown failures.
* `RadioSource.id` and `RadioSource.headers`. Headers reach redirects and HLS segments on both platforms. On iOS only `User-Agent` and `Cookie` are sent unless `allowUnsupportedHeaders` is on.
* `FakeRadioPlayer` in `package:flutter_radio_player/testing.dart` for widget tests.
* Every command completes after the native player applied it, with `state` already up to date.
* Android Auto: a "Stations" browse tree, tap to play, next and previous, and a cold start with the app closed. Opt-in through a manifest entry. See "Cars" in the [README](https://github.com/Sithira/FlutterRadioPlayer/blob/master/README.md).
* CarPlay: a Swift bridge for a host-written CarPlay scene, and an example scene delegate. The host adds the entitlement and the `Info.plist` scene.
* A restore provider on each platform (`RadioPlayer.setRestoreProvider` in Kotlin, `RadioPlayerCore.setRestoreProvider` in Swift), so a car can start the player with the app closed. The plugin stores nothing.
* A public native API for host code: `RadioPlayerClient` (Kotlin) and `RadioPlayerCore` (Swift).
* A rewritten README and migration guide.

### Fixed

* Android: the media notification follows the ICY song title and no longer uses the launcher icon (a bundled monochrome icon is the default).
* Android: the notification is removed on `stop()`, and `stopOnTaskRemoved: false` keeps playback going after the task is removed.
* iOS: the song title comes only from the ICY `StreamTitle`, not from `StreamUrl`.
* iOS: the audio session is activated when playback is requested instead of at launch, and deactivated on `stop()`.
* iOS: audio interruptions and lost routes are followed, and the player is rebuilt after a media services reset.

### Build

* Dart 3.12, Flutter 3.44, Pigeon 30.0.4, `flutter_lints` 6.
* Android: minSdk 24, Java 17, compileSdk 36, Media3 1.11.1 (pinned). `kotlin-android` and `buildscript` are gone from the plugin, so it builds with and without Flutter's built-in Kotlin. `WAKE_LOCK` is merged into the manifest.
* iOS: iOS 15, and the Swift package depends on `FlutterFramework`. CocoaPods is still supported.
* CI: floor and stable Flutter matrix, native API checks, integration suites on Android and iOS, and a check that the package README matches the root README.

# 5.0.0-dev.2

* **Breaking:** the 5.0 API replaces the 4.x one. There is no compatibility layer.
  * `FlutterRadioPlayer.instance` is the only way to get the player; the public
    constructor and `dispose()` are gone. One player per process, shared by every
    Flutter engine.
  * `setSources(sources, {initialIndex, autoPlay})` replaces `initialize`. It keeps
    a playing station that is still in the list (matched by `RadioSource.id`) and
    opens no connection until playback is requested.
  * `play({index})` replaces `jumpToSourceAtIndex` and always plays;
    `next()`/`previous()` replace `nextSource()`/`previousSource()` and keep the
    play state. New `stop()` and `setOptions(RadioPlayerOptions)`.
  * Every command completes after the native player applied it, with `state`
    already updated. Only invalid arguments throw (`RangeError`, `ArgumentError`).
  * `isPlayingStream`, `nowPlayingStream`, `volumeStream`, `getVolume()` and
    `VolumeInfo` are removed; use `state`, `stateStream`, or the player as a
    `ValueListenable`.
  * `RadioPlayerState` gains `sources`, `isPlaying`, `isLoading` and
    `isReconnecting`; `currentSource` is a getter. Default volume is 1.0.
  * `RadioSource` gains `id` and `headers` (headers are not sent yet).
    `NowPlayingInfo.title` is non-null and gains `artist`/`song`.
* New `RadioPlayerBuilder` widget and `package:flutter_radio_player/testing.dart`
  with `FakeRadioPlayer`.
* Not in this pre-release yet: reconnect, per-source headers, live resume after a
  long pause, and Android Auto / CarPlay.

# 5.0.0-dev.1

First 5.0 pre-release. Build requirements change; the Dart API and behaviour are the same as 4.2.0.

* Requires Dart 3.12 and Flutter 3.44 or later.
* Android: minSdk 24, Java 17, compileSdk 36. The plugin no longer applies the
  Kotlin Gradle Plugin (`kotlin-android`) and has no `buildscript` of its own,
  following Flutter's built-in Kotlin migration. It builds in apps that use
  built-in Kotlin and in apps that still apply the Kotlin Gradle Plugin.
* Android: Media3 1.11.1, pinned to that exact version.
* iOS: iOS 15 or later. Apps created with Flutter 3.44 or earlier must raise the
  Podfile `platform` and `IPHONEOS_DEPLOYMENT_TARGET` to 15.0.
* iOS: the Swift package declares the `FlutterFramework` dependency. CocoaPods
  stays supported.

# 4.2.0

* Added `FlutterRadioPlayer.instance`, `state` and `stateStream`. The state
  holds the playback status (idle, loading, playing, paused, error), the current
  index and source, the now-playing title, the volume and the pending error. A
  new `stateStream` listener first receives the latest state, then live updates.
  `state` is eventually consistent: it reflects the last update received from
  the platform, not the result of the last call. `FlutterRadioPlayer()` still
  works, but every instance drives the same native player. No existing API was
  removed, renamed or changed in meaning.
* Added `RadioPlayerState`, `PlaybackStatus`, `RadioPlayerError` and
  `RadioPlayerErrorCode`. Android emits the error codes `network` and
  `unknown`; iOS emits `invalidSource`, `network` and `unknown`. The remaining
  codes are reserved and are not emitted in 4.x.
* Playback errors are now reported: the state moves to `error` and
  `state.error` holds the code and a message. There is no automatic retry. A
  user-initiated `play()` or `playOrPause()` after a failure retries the current
  source; switching source or calling `initialize()` also clears the error.
* `isPlayingStream`, `nowPlayingStream` and `volumeStream` are now derived from
  the state. They are single shared streams, so several listeners at once work.
  They no longer emit the same value twice in a row and, as before, they do not
  replay the latest value to new listeners. They keep their per-platform
  meaning (on iOS `isPlayingStream` is `true` while buffering, on Android only
  while audio is playing).
* `dispose()` followed by `initialize()` now works repeatedly on both platforms.
* `play()`, `pause()`, `playOrPause()`, `nextSource()`, `previousSource()` and
  `jumpToSourceAtIndex()` called before `initialize()` or after `dispose()` are
  ignored and now log a warning. `initialize()` does not need to be awaited
  before the next call.
* Android: the playback controller and service are created by `initialize()`
  instead of when the plugin attaches to the engine.
* Android: `dispose()` stops the playback service and the notification, and the
  state returns to idle. A `dispose()` issued while `initialize()` is still
  connecting completes quietly.
* Android: the notification's content intent is now built in the service from
  the app's launcher intent, so tapping the notification opens the launcher
  activity (before, the Activity that was attached at the time). This avoids a
  possible crash when the service starts without an Activity.
* Android: playback pauses when headphones are unplugged (iOS already did).
* Android: `setVolume()` before `initialize()` is ignored and logged. It never
  took effect before either, because `initialize()` resets the volume to 0.5.
* iOS: the audio session is no longer activated when the plugin registers or on
  `initialize()`, only when playback starts, so other apps' audio is not
  interrupted at launch.
* iOS: `dispose()` followed by `initialize()` restores state updates and the
  lock-screen controls.
* iOS: `play()` before `initialize()` used to take effect once a stream was
  loaded; it is now ignored. `setVolume()` before `initialize()` still works.
* iOS: a source without artwork no longer shows the previous source's artwork,
  and artwork from a slow download no longer lands on a later source.
* iOS: after an audio interruption (call, Siri) playback resumes only if it was
  active before the interruption.
* iOS: switching to an invalid source (unparsable URL or one without a scheme)
  moves to that entry, stops the previous stream and reports `invalidSource`
  instead of silently continuing the old stream.
* `initialize([])` leaves the player with no sources: the current stream stops,
  the state is idle, and on iOS the lock-screen info is cleared. On Android this
  replaces the old behaviour of pausing and keeping the previous list.
* iOS: `isPlayingStream` no longer reports `true` while the player waits with
  nothing loaded.
* iOS: `dispose()` without a prior `initialize()` no longer clears the system
  now-playing info.
* Platform interface: added `state` and `stateStream` to
  `FlutterRadioPlayerPlatform`. They throw `UnimplementedError` by default, so
  existing platform implementations keep working.
* Docs: added a "Player state" section (state, errors, legacy streams, call
  ordering); corrected the Android permission note (`INTERNET` must be declared
  by the app), the `compileSdk` value in the migration guide and the example
  link.
* Examples are driven from `stateStream`; CI now builds the example for
  Android and iOS.

# 4.1.0

* Converted all HostApi methods to Pigeon `@async`; platform calls now wait for
  genuine readiness instead of being silently buffered. Dart `Future`s complete
  only after the underlying platform operation actually runs. No public Dart API
  changes.
* Android: replaced ad-hoc pending-operations queue with the native Media3
  `ListenableFuture<MediaController>` readiness gate; listeners run on
  `ContextCompat.getMainExecutor` for correct thread affinity and errors surface
  as `FlutterError` to Dart instead of being swallowed.
* Android: removed bogus `Player.STATE_READY -> false` emission that could report
  `isPlaying = false` during a buffer stall mid-playback.
* Android: `VolumeInfo.isMuted` now honestly reflects `volume == 0`.
* Android: artwork URL detection now checks `http://` / `https://` prefix instead of
  substring `contains("http")`.
* Android: `FlutterLoader` lookup now uses the `FlutterInjector.instance()`
  singleton instead of reinitializing per asset load.
* Android: `dispose()` now also stops the playback service.
* iOS: `onPlaybackStateChanged` no longer emits `false` during buffer stalls
  mid-playback (now uses `timeControlStatus != .paused`). Lock-screen playback
  rate still tracks the precise `.playing` state.
* iOS: `dispose()` now removes notification observers and deactivates the
  `AVAudioSession` with `.notifyOthersOnDeactivation` so other audio apps can
  resume. `initialize()` re-attaches observers to support dispose/reinit cycles.

# 4.0.2

* iOS: Added Swift Package Manager support
* Android: Bumped Media3 to 1.10.0, compileSdk to 36, aligned Kotlin to 2.1.20

# 4.0.1

* Added dartdoc comments to all public API elements across app-facing and platform interface packages
* Added example app (`packages/flutter_radio_player/example/`) for pub.dev scoring

# 4.0.0

* **BREAKING**: Full rewrite with federated plugin architecture (monorepo)
* **BREAKING**: Replaced `List<Map<String, String>>` with typed `RadioSource` model
* **BREAKING**: Renamed stream getters (`getPlaybackStream()` → `isPlayingStream`, etc.)
* **BREAKING**: Renamed `prevSource()` → `previousSource()`
* **BREAKING**: `getVolume()` now returns `Future<double>` (non-nullable)
* Added Pigeon for type-safe platform channels (replaces manual method/event channels)
* iOS: Replaced SwiftAudioEx with direct AVFoundation (no third-party deps)
* iOS: Raised minimum deployment target to 14.0
* iOS: Implemented `playOrPause()` (was missing)
* iOS: Added artwork URL support (was asset-only)
* iOS: Fixed volume event double-emission bug
* Added `dispose()` method on both platforms
* Added CI/CD via GitHub Actions
* Removed kotlinx-serialization dependency on Android

# 3.0.2

* Added foreground title when title was provided along with artist title

# 3.0.1

* Added missing method `jumpToSourceIndex(index)`

# 3.0.0

* Completely Rewritten from scratch with backward compatibility in-mind
* Now supports album arts in both iOS and Android platforms
* Better support for platform native companion playbacks like watchOS, wearOS, CarPlay, and Android Auto
* Multiple bugfixes and enhancements from previous versions

# 2.0.3

* Bugfixes for Android 14+

# 2.0.2

* Fixed compiling error.

# 2.0.1

* Updated for better rating

# 2.0.0

* Completely Rewritten from scratch with backward compatibility in-mind
* Supports multiple media-sources
* Better Events / Reactivity
* Better watchOS / WearOS support
* Better native control support
* New methods to control the player better

# 1.1.0

* Updated to NULL-SAFETY
* Updated exo-player version
* Bug fixes and improvements

# 1.0.7

* Fixed media meta-data on iOS

# 1.0.6

* Fixed media meta-data bug and dynamic URL changing issue.

# 1.0.5

Fixed bugs, reorganized code and improved documentation.

* Added setUrl method to dynamically change the playing URL.
* Improved documentation.

# 1.0.4

Fixed bugs and slightly improved documentation.

* Fixed an issue where player failed to bind to the application context.
* Fixed an issue with EventSink.
* Fixed a typo in the pubspec

# 1.0.3

* Fixed pubpec

# 1.0.2

* Fixed pubpec

# 1.0.1

* Fixed pubpec

# 1.0.0

* Updated Read me.

# 0.0.1

* Initial Release of FlutterRadioPlayer