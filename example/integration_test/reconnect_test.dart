import 'dart:io' show Platform;

import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';

import 'fixtures/icy_server.dart';

const _timeout = Duration(seconds: 40);
const _holdAfterGiveUp = int.fromEnvironment('FRP_HOLD_AFTER_GIVE_UP');
const _manualOutage = int.fromEnvironment('FRP_MANUAL_OUTAGE');

final player = FlutterRadioPlayer.instance;
late IcyServer server;

Future<RadioPlayerState> _until(bool Function(RadioPlayerState s) test) {
  if (test(player.state)) return Future.value(player.state);
  return player.stateStream.firstWhere(test).timeout(_timeout);
}

Future<void> _audible() => _until((s) => s.status == PlaybackStatus.playing);

Future<void> _reconnecting() => _until(
  (s) => s.status == PlaybackStatus.loading && s.error != null,
);

Future<void> _start({Duration giveUpAfter = const Duration(minutes: 1)}) async {
  await player.setOptions(
    RadioPlayerOptions(reconnect: ReconnectPolicy(giveUpAfter: giveUpAfter)),
  );
  await player.setSources([
    RadioSource(url: server.url('/stream'), title: 'Reconnect'),
  ], autoPlay: true);
  await _audible();
}

List<RadioPlayerState> _record() {
  final seen = <RadioPlayerState>[];
  player.stateStream.listen(seen.add);
  return seen;
}

void _expectUninterruptedReconnect(List<RadioPlayerState> seen) {
  final start = seen.indexWhere((s) => s.error != null);
  final end = seen.lastIndexWhere((s) => s.error != null);
  expect(start, isNonNegative);
  for (final state in seen.sublist(start, end + 1)) {
    expect(state.status, PlaybackStatus.loading, reason: '$state');
    expect(state.error, isNotNull, reason: '$state');
  }
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    server = await IcyServer.start();
  });

  tearDown(() async {
    await player.setSources(const []);
    await player.setOptions(const RadioPlayerOptions());
    await server.close();
  });

  test('a dropped connection reconnects and clears the error', () async {
    await _start();
    final seen = _record();
    await server.stopListening();
    await _reconnecting();
    expect(player.state.error?.code, isNotNull);

    await server.resumeListening();
    final recovered = await _until(
      (s) => s.status == PlaybackStatus.playing && s.error == null,
    );
    expect(recovered.error, isNull);
    _expectUninterruptedReconnect(seen);
  });

  test('a clean server close is a lost connection', () async {
    await _start();
    final requests = server.requestCount;
    final seen = _record();
    server.endStreamsCleanly();
    await _reconnecting();
    await _until((s) => s.status == PlaybackStatus.playing && s.error == null);
    expect(server.requestCount, greaterThan(requests));
    _expectUninterruptedReconnect(seen);
  });

  test('a chunked stream ending cleanly is reconnected too', () async {
    server.setChunked(true);
    await _start();
    server.endStreamsCleanly();
    await _reconnecting();
    await _until((s) => s.status == PlaybackStatus.playing && s.error == null);
  });

  test('an outage longer than giveUpAfter ends in error', () async {
    await _start(giveUpAfter: const Duration(seconds: 8));
    await server.stopListening();
    await _reconnecting();
    final failed = await _until((s) => s.status == PlaybackStatus.error);
    expect(failed.error, isNotNull);
    // ignore: avoid_print
    print('FRP gave up: ${failed.error}');
    if (_holdAfterGiveUp > 0) {
      await Future<void>.delayed(const Duration(seconds: _holdAfterGiveUp));
    }
    expect(player.state.status, PlaybackStatus.error);

    await server.resumeListening();
    await player.play();
    await _until((s) => s.status == PlaybackStatus.playing && s.error == null);
  }, timeout: const Timeout(Duration(minutes: 2)));

  test('a 404 is one request and an error', () async {
    server.setStatus(404);
    await player.setOptions(const RadioPlayerOptions());
    await player.setSources([
      RadioSource(url: server.url('/missing'), title: 'Missing'),
    ], autoPlay: true);
    final failed = await _until((s) => s.status == PlaybackStatus.error);
    expect(failed.error?.code, RadioPlayerErrorCode.httpStatus);
    await Future<void>.delayed(const Duration(seconds: 4));
    expect(server.requestCount, 1);
    expect(player.state.status, PlaybackStatus.error);
  });

  test('a 503 is retried', () async {
    server.setStatus(503);
    await player.setSources([
      RadioSource(url: server.url('/busy'), title: 'Busy'),
    ], autoPlay: true);
    await _reconnecting();
    while (server.requestCount < 3) {
      await Future<void>.delayed(const Duration(milliseconds: 200));
    }
    expect(player.state.error?.code, RadioPlayerErrorCode.httpStatus);
    server.setStatus(200);
    await _until((s) => s.status == PlaybackStatus.playing && s.error == null);
  });

  test('pausing during a reconnect cancels it and clears the error', () async {
    await _start();
    await server.stopListening();
    await _reconnecting();
    await player.pause();
    final paused = await _until((s) => s.status == PlaybackStatus.paused);
    expect(paused.error, isNull);
    await server.resumeListening();
    await Future<void>.delayed(const Duration(seconds: 5));
    expect(player.state.status, PlaybackStatus.paused);
    expect(player.state.error, isNull);
  });

  test('a clean close with several sources reconnects the same source', () async {
    await player.setOptions(const RadioPlayerOptions());
    await player.setSources([
      for (var i = 0; i < 3; i++)
        RadioSource(url: server.url('/s$i'), title: 'S$i'),
    ], autoPlay: true);
    await _audible();
    final seen = _record();
    server.endStreamsCleanly();
    await _reconnecting();
    await _until((s) => s.status == PlaybackStatus.playing && s.error == null);
    expect(seen.map((s) => s.currentIndex).toSet(), {0});
    expect(server.requests.where((r) => r.path == '/s1').length, lessThan(2));
    expect(server.requests.where((r) => r.path == '/s2'), isEmpty);
    expect(player.state.currentIndex, 0);
  });

  test('a file with a known length stops at its end', () async {
    server.setFinite(3);
    await player.setOptions(const RadioPlayerOptions());
    await player.setSources([
      for (var i = 0; i < 3; i++)
        RadioSource(url: server.url('/f$i'), title: 'F$i'),
    ], autoPlay: true);
    await _audible();
    final seen = _record();

    await _until((s) => s.status == PlaybackStatus.paused);
    await Future<void>.delayed(const Duration(seconds: 4));
    expect(player.state.status, PlaybackStatus.paused);
    expect(player.state.currentIndex, 0);
    expect(player.state.error, isNull);
    expect(seen.every((s) => s.error == null && s.currentIndex == 0), isTrue);
    expect(
      server.requests.where((r) => r.path == '/f0').length,
      lessThan(Platform.isIOS ? 4 : 3),
    );

    await player.play();
    await _audible();
    await _until((s) => s.status == PlaybackStatus.paused);
    expect(player.state.currentIndex, 0);
    expect(player.state.error, isNull);

    await player.next();
    expect(player.state.currentIndex, 1);
  }, timeout: const Timeout(Duration(minutes: 2)));

  test('manual outage with the app in the background', () async {
    await _start(giveUpAfter: const Duration(seconds: 25));
    // ignore: avoid_print
    print('FRP PLAYING');
    await Future<void>.delayed(const Duration(seconds: _manualOutage));
    await server.stopListening();
    // ignore: avoid_print
    print('FRP OUTAGE');
    await _until((s) => s.status == PlaybackStatus.error);
    // ignore: avoid_print
    print('FRP GAVE UP');
    await Future<void>.delayed(const Duration(seconds: 14));
    await server.resumeListening();
    // ignore: avoid_print
    print('FRP SERVER BACK ${player.state.status}');
    await Future<void>.delayed(const Duration(seconds: 30));
    // ignore: avoid_print
    print('FRP FINAL ${player.state.status} ${player.state.error}');
  }, skip: _manualOutage == 0, timeout: const Timeout(Duration(minutes: 5)));
}
