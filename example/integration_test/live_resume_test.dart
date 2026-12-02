import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';

import 'fixtures/icy_server.dart';

const _timeout = Duration(seconds: 40);
const _mediaKey = bool.fromEnvironment('FRP_MEDIA_KEY');

final player = FlutterRadioPlayer.instance;
late IcyServer server;

Future<RadioPlayerState> _until(bool Function(RadioPlayerState s) test) {
  if (test(player.state)) return Future.value(player.state);
  return player.stateStream.firstWhere(test).timeout(_timeout);
}

Future<void> _audible() =>
    _until((s) => s.status == PlaybackStatus.playing && s.error == null);

Future<void> _start({String path = '/stream'}) async {
  await player.setSources([
    RadioSource(url: server.url(path), title: 'Resume'),
  ], autoPlay: true);
  await _audible();
}

Future<void> _requestAfter(int count) async {
  final deadline = DateTime.now().add(_timeout);
  while (server.requestCount <= count) {
    if (DateTime.now().isAfter(deadline)) fail('no request after $count');
    await Future<void>.delayed(const Duration(milliseconds: 100));
  }
}

Future<void> _pausedFor(Duration duration) async {
  await player.pause();
  await _until((s) => s.status == PlaybackStatus.paused);
  await Future<void>.delayed(duration);
}

Future<List<RadioPlayerState>> _recordWhile(
  Future<void> Function() body,
) async {
  final seen = <RadioPlayerState>[];
  final subscription = player.stateStream.listen(seen.add);
  await body();
  await subscription.cancel();
  return seen;
}

void _expectNeverIdleOrError(List<RadioPlayerState> seen) {
  for (final state in seen) {
    expect(state.status, isNot(PlaybackStatus.idle), reason: '$state');
    expect(state.status, isNot(PlaybackStatus.error), reason: '$state');
    expect(state.error, isNull, reason: '$state');
  }
}

int _playerRequests() =>
    server.requests.where((r) => r.headers.containsKey('icy-metadata')).length;

int _seconds(String title) => int.parse(title.substring(2));

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    server = await IcyServer.start();
  });

  tearDown(() async {
    await player.setSources(const []);
    await server.close();
  });

  test('pause 5 s then play resumes from the buffer', () async {
    await _start();
    final requests = server.requestCount;
    await _pausedFor(const Duration(seconds: 5));
    final seen = await _recordWhile(() async {
      await player.play();
      await _audible();
      await Future<void>.delayed(const Duration(seconds: 4));
    });
    expect(server.requestCount, requests);
    expect(player.state.status, PlaybackStatus.playing);
    _expectNeverIdleOrError(seen);
  });

  test('pause 35 s then play reloads and plays live', () async {
    server.setClockTitles(true);
    await _start();
    final startedAt = DateTime.now();
    await _until((s) => s.nowPlaying?.title.startsWith('T+') ?? false);
    final requests = server.requestCount;
    await _pausedFor(const Duration(seconds: 35));
    expect(player.state.status, PlaybackStatus.paused);
    expect(player.state.error, isNull);

    final seen = await _recordWhile(() async {
      await player.play();
      await _requestAfter(requests);
      await _audible();
    });
    _expectNeverIdleOrError(seen);

    final live = await _until(
      (s) =>
          s.status == PlaybackStatus.playing &&
          (s.nowPlaying?.title.startsWith('T+') ?? false),
    );
    final behind =
        DateTime.now().difference(startedAt).inSeconds -
        _seconds(live.nowPlaying!.title);
    expect(behind, lessThan(10));
  }, timeout: const Timeout(Duration(minutes: 2)));

  test(
    'the title survives a short pause and a long pause reloads it',
    () async {
      await _start();
      await _until((s) => s.nowPlaying?.title == 'Test Title');
      await _pausedFor(const Duration(seconds: 3));
      expect(player.state.nowPlaying?.title, 'Test Title');
      await player.play();
      await _audible();
      server.setTitle('Next Song');
      await _until((s) => s.nowPlaying?.title == 'Next Song');
      await _pausedFor(const Duration(seconds: 35));
      await player.play();
      await _audible();
      final title = await _until((s) => s.nowPlaying?.title == 'Next Song');
      expect(title.status, PlaybackStatus.playing);
    },
    timeout: const Timeout(Duration(minutes: 2)),
  );

  test('a connection dropped while paused is not an error', () async {
    await _start();
    final requests = server.requestCount;
    await _pausedFor(const Duration(seconds: 1));
    server.dropConnections();
    final seen = await _recordWhile(
      () => Future<void>.delayed(const Duration(seconds: 8)),
    );
    expect(player.state.status, PlaybackStatus.paused);
    expect(player.state.error, isNull);
    for (final state in seen) {
      expect(state.status, PlaybackStatus.paused, reason: '$state');
      expect(state.error, isNull, reason: '$state');
    }

    await player.play();
    await _requestAfter(requests);
    await _audible();
  }, timeout: const Timeout(Duration(minutes: 2)));

  test('a server gone for a long pause recovers when it returns', () async {
    await _start();
    await _pausedFor(const Duration(seconds: 1));
    await server.stopListening();
    await Future<void>.delayed(const Duration(seconds: 35));
    expect(player.state.status, PlaybackStatus.paused);
    expect(player.state.error, isNull);

    await server.resumeListening();
    await player.play();
    await _audible();
  }, timeout: const Timeout(Duration(minutes: 2)));

  test('a finite file paused 35 s resumes where it was', () async {
    server.setFinite(180);
    await _start();
    await Future<void>.delayed(const Duration(seconds: 3));
    final requests = _playerRequests();
    await _pausedFor(const Duration(seconds: 35));
    final seen = await _recordWhile(() async {
      await player.play();
      await _audible();
      await Future<void>.delayed(const Duration(seconds: 4));
    });
    expect(_playerRequests(), requests);
    expect(player.state.status, PlaybackStatus.playing);
    _expectNeverIdleOrError(seen);
  }, timeout: const Timeout(Duration(minutes: 2)));

  test(
    'a media key resumes after a long pause like play()',
    () async {
      await _start();
      final requests = server.requestCount;
      await _pausedFor(const Duration(seconds: 35));
      // ignore: avoid_print
      print('FRP READY_FOR_MEDIA_KEY');
      final seen = await _recordWhile(() async {
        await _until((s) => s.status == PlaybackStatus.playing);
      });
      await _audible();
      expect(server.requestCount, greaterThan(requests));
      _expectNeverIdleOrError(seen);
    },
    skip: !_mediaKey,
    timeout: const Timeout(Duration(minutes: 3)),
  );
}
