# 5.0.0

The Android implementation is rewritten around a service that owns the player. See the [migration guide](https://github.com/Sithira/FlutterRadioPlayer/blob/master/MIGRATION.md#migrating-from-4x-to-50).

### Breaking

* Implements the 5.0 platform interface. `PlaybackService` owns the source list and the options; each Flutter engine talks to it through its own `RadioPlayerClient`, so every engine sees the same player.
* Nothing connects until playback is requested. Refreshing the list around the playing station does not interrupt it.
* `next` and `previous` keep the play state, from Dart and from the notification, and follow `wrapAround`.
* `isPlaying` is true while buffering, and `playOrPause` pauses while buffering. The default volume is 1.0, and it is no longer reset by `setSources`.
* The notification and the media session follow the ICY song title, with the station name below it. The notification no longer uses the launcher icon.
* A URL that is not an absolute `http` or `https` URL gives an `invalidSource` error when played.
* minSdk 24, Java 17, Media3 1.11.1.

### Added

* Reconnect with exponential backoff, inside the player's load error handling, for network, timeout, 5xx and unknown failures; finite sources stop at their end instead of retrying.
* Error classification into `RadioPlayerErrorCode`, including `backgroundRestricted` when the system refuses to start the foreground service.
* After more than 30 seconds paused, a live stream is reloaded and resumes live.
* Per-source `headers`, sent on redirects and HLS segments (`Authorization` is dropped on a redirect to another host).
* `AndroidOptions.notificationIcon` and a bundled monochrome default icon; `AndroidOptions.stopOnTaskRemoved`.
* Android Auto, opt-in with the `me.sithiramunasinghe.flutter_radio_player.CAR_SUPPORT` manifest entry: the service is exported, with a "Stations" browse tree, tap to play, an artwork provider, and `MediaButtonReceiver` for head units and headsets. The plugin ships `automotive_app_desc.xml`.
* `RadioPlayer.setRestoreProvider` and `RadioPlayerRestoreProvider`, so the service can restore the list for a cold start from a car or headset.
* A public native API: `RadioPlayerClient`, `RadioPlayerSnapshot`, `RadioSourceInfo`, `RadioPlayerOptionsInfo` and related types, with no Flutter imports. Call it on the main thread.
* The `WAKE_LOCK` permission is merged into the manifest.

### Fixed

* The notification is removed on `stop()`.
* A short loss of audio focus (a navigation prompt, say) is reported as `paused`.
* Only your own app can change the list or options through the media session. Stream URLs and headers never appear in session metadata.

### Build

* Dart 3.12, Flutter 3.44. Java 17, compileSdk 36.
* No `kotlin-android` and no `buildscript` in the plugin: it builds with and without Flutter's built-in Kotlin. JVM tests run on JUnit 5 and Robolectric, and CI checks the public ABI.

# 5.0.0-dev.2

* **Breaking:** implements the 5.0 platform interface over a rewritten native
  core: `PlaybackService` owns the source list and options; each Flutter engine
  talks to it through its own `RadioPlayerClient`.
* Nothing connects until playback is requested; refreshing the list around the
  playing station does not interrupt it.
* Notification and lock-screen next/previous follow `wrapAround`.
* Only this app can change the list or options through the media session; stream
  URLs and headers never appear in session metadata.

# 5.0.0-dev.1

First 5.0 pre-release. Build requirements change; the Dart API and behaviour are the same as 4.2.0.

* Requires Dart 3.12 and Flutter 3.44 or later.
* Android: minSdk 24, Java 17, compileSdk 36. The plugin no longer applies the
  Kotlin Gradle Plugin (`kotlin-android`) and has no `buildscript` of its own,
  following Flutter's built-in Kotlin migration. It builds in apps that use
  built-in Kotlin and in apps that still apply the Kotlin Gradle Plugin.
* Android: Media3 1.11.1, pinned to that exact version.
* Platform channel code regenerated with Pigeon 30.0.4. No channel change.

# 4.2.0

* Added the state snapshot (`state`, `stateStream`). The three legacy streams
  are now derived from it: single shared streams that support several listeners,
  no longer emit identical consecutive values and do not replay.
* `dispose()` followed by `initialize()` works repeatedly. The controller and
  the service are created by `initialize()` instead of at engine attach.
  `dispose()` stops the service and the notification and the state returns to
  idle. A `dispose()` issued while `initialize()` is still connecting completes
  quietly.
* `play()`, `pause()`, `playOrPause()`, `nextSource()`, `previousSource()` and
  `jumpToSourceAtIndex()` before `initialize()` or after `dispose()` are ignored
  and log a warning. `setVolume()` is also ignored and logged there; it never
  took effect before, as `initialize()` resets the volume to 0.5.
* `initialize([])` clears the playlist and stops playback, so the state is
  idle. Before, it paused and kept the previous list.
* Playback errors are reported in the state (`network` for connection failures
  and timeouts, `unknown` otherwise). A user-initiated `play()` or
  `playOrPause()` after a failure re-prepares the current source.
* The service builds the notification's content intent from the app's launcher
  intent, which avoids a possible crash when it starts without an Activity.
  Tapping the notification opens the launcher activity (before, the Activity
  that was attached at the time).
* Pauses when headphones are unplugged.
* Requires `flutter_radio_player_platform_interface` ^4.2.0.

# 4.1.0

* Converted all HostApi methods to Pigeon `@async`; replaced ad-hoc pending-ops
  queue with the native Media3 `ListenableFuture<MediaController>` readiness
  gate, dispatched on `ContextCompat.getMainExecutor`. Errors surface as
  `FlutterError` to Dart instead of being swallowed.
* Removed incorrect `Player.STATE_READY -> false` emission that could report
  `isPlaying = false` during a buffer stall mid-playback.
* `VolumeInfo.isMuted` now honestly reflects `volume == 0`.
* Artwork URL detection now checks `http://` / `https://` prefix instead of
  substring `contains("http")`.
* `FlutterLoader` lookup now goes through `FlutterInjector.instance()` singleton
  rather than reinitializing per asset load.
* `dispose()` now also stops the `PlaybackService`.

# 4.0.2

* Bumped Media3 to 1.10.0 (exoplayer, exoplayer-hls, session, common)
* Bumped compileSdk to 36
* Bumped Mockito test dependency to 5.23.0
* Aligned example app Kotlin version to 2.1.20

# 4.0.1

* Dependency updates

# 4.0.0

* Initial release as federated package
