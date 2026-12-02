import 'package:flutter/services.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';

import 'fixtures/icy_server.dart';

const _timeout = Duration(seconds: 30);
const _host = MethodChannel('frp_test_host');

final player = FlutterRadioPlayer.instance;
late IcyServer server;

Future<RadioPlayerState> _until(bool Function(RadioPlayerState s) test) {
  if (test(player.state)) return Future.value(player.state);
  return player.stateStream.firstWhere(test).timeout(_timeout);
}

Future<void> _audible() => _until((s) => s.status == PlaybackStatus.playing);

Future<Map<String, String?>> _surface() async {
  final raw = await _host.invokeMapMethod<String, String?>(
    'playerNotification',
  );
  return raw ?? const {};
}

Future<Map<String, String?>> _surfaceWhere(
  bool Function(Map<String, String?> surface) test,
) async {
  final deadline = DateTime.now().add(_timeout);
  var surface = await _surface();
  while (!test(surface)) {
    if (DateTime.now().isAfter(deadline)) {
      fail('notification never matched, last: $surface');
    }
    await Future<void>.delayed(const Duration(milliseconds: 200));
    surface = await _surface();
  }
  return surface;
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    server = await IcyServer.start(title: 'Artist One - Song One');
    await player.setOptions(
      const RadioPlayerOptions(
        reconnect: ReconnectPolicy(giveUpAfter: Duration(seconds: 30)),
      ),
    );
  });

  tearDown(() async {
    await player.setSources(const []);
    await player.setOptions(const RadioPlayerOptions());
    await server.close();
  });

  group('metadata single owner', () {
    test(
      'the notification, the session and nowPlaying follow the ICY title',
      () async {
        await player.setSources([
          RadioSource(url: server.url('/a'), title: 'Station A'),
          RadioSource(url: server.url('/b'), title: 'Station B'),
        ], autoPlay: true);
        await _audible();

        final first = await _until((s) => s.nowPlaying != null);
        expect(first.nowPlaying!.title, 'Artist One - Song One');
        expect(first.nowPlaying!.artist, 'Artist One');
        expect(first.nowPlaying!.song, 'Song One');
        var surface = await _surfaceWhere(
          (s) => s['sessionTitle'] == 'Artist One - Song One',
        );
        expect(surface['title'], 'Artist One - Song One');
        expect(surface['sessionArtist'], 'Station A');
        expect(surface['text'], 'Station A');

        final requestsToA = server.requests.where((r) => r.path == '/a').length;
        server.setTitle('Artist Two - Song Two');
        final second = await _until(
          (s) => s.nowPlaying?.title == 'Artist Two - Song Two',
        );
        expect(second.nowPlaying!.song, 'Song Two');
        surface = await _surfaceWhere(
          (s) =>
              s['sessionTitle'] == 'Artist Two - Song Two' &&
              s['title'] == 'Artist Two - Song Two',
        );
        expect(surface['title'], 'Artist Two - Song Two');
        expect(
          server.requests.where((r) => r.path == '/a'),
          hasLength(requestsToA),
        );

        server.setTitle('');
        await player.next();
        final switched = await _until((s) => s.currentIndex == 1);
        expect(switched.nowPlaying, isNull);
        surface = await _surfaceWhere(
          (s) => s['sessionTitle'] != 'Artist Two - Song Two',
        );
        expect(surface['sessionTitle'], isNot('Artist Two - Song Two'));
      },
    );

    test(
      'a source switch clears all three until the new source sends a title',
      () async {
        server.setTitle('Old Artist - Old Song');
        await player.setSources([
          RadioSource(url: server.url('/a'), title: 'Station A'),
          RadioSource(url: server.url('/b'), title: 'Station B'),
        ], autoPlay: true);
        await _until((s) => s.nowPlaying?.title == 'Old Artist - Old Song');
        await _surfaceWhere(
          (s) => s['sessionTitle'] == 'Old Artist - Old Song',
        );

        server.setClockTitles(true);
        server.setTitle('');
        await player.next();
        final cleared = await _until((s) => s.currentIndex == 1);
        expect(cleared.nowPlaying?.title, isNot('Old Artist - Old Song'));
        final surface = await _surfaceWhere(
          (s) => s['sessionTitle'] != 'Old Artist - Old Song',
        );
        expect(surface['sessionTitle'], isNot('Old Artist - Old Song'));
        final fresh = await _until((s) => s.nowPlaying != null);
        expect(fresh.nowPlaying!.title, startsWith('T+'));
        server.setClockTitles(false);
      },
    );

    test('stop clears the title everywhere', () async {
      await player.setSources([
        RadioSource(url: server.url('/a'), title: 'Station A'),
      ], autoPlay: true);
      await _until((s) => s.nowPlaying != null);
      await _surfaceWhere((s) => s['sessionTitle'] == 'Artist One - Song One');

      await player.stop();
      expect(player.state.nowPlaying, isNull);
      final stopped = await _until((s) => s.nowPlaying == null);
      expect(stopped.nowPlaying, isNull);
      await Future<void>.delayed(const Duration(seconds: 1));
      expect(player.state.nowPlaying, isNull);
      final surface = await _surface();
      expect(surface['sessionTitle'], isNot('Artist One - Song One'));
      expect(surface['title'], isNot('Artist One - Song One'));
    });

    test('the title survives a reconnect and clears on give-up', () async {
      await player.setOptions(
        const RadioPlayerOptions(
          reconnect: ReconnectPolicy(giveUpAfter: Duration(seconds: 8)),
        ),
      );
      await player.setSources([
        RadioSource(url: server.url('/a'), title: 'Station A'),
      ], autoPlay: true);
      await _until((s) => s.nowPlaying != null);

      final seen = <RadioPlayerState>[];
      final sub = player.stateStream.listen(seen.add);
      await server.stopListening();
      await _until(
        (s) => s.status == PlaybackStatus.loading && s.error != null,
      );
      await Future<void>.delayed(const Duration(seconds: 3));
      expect(player.state.nowPlaying?.title, 'Artist One - Song One');
      var surface = await _surface();
      expect(surface['sessionTitle'], 'Artist One - Song One');

      await server.resumeListening();
      await _until(
        (s) => s.status == PlaybackStatus.playing && s.error == null,
      );
      expect(
        seen
            .where((s) => s.error != null)
            .every((s) => s.nowPlaying?.title == 'Artist One - Song One'),
        isTrue,
      );
      surface = await _surface();
      expect(surface['sessionTitle'], 'Artist One - Song One');

      await server.stopListening();
      await _until((s) => s.status == PlaybackStatus.error);
      expect(player.state.nowPlaying, isNull);
      surface = await _surface();
      expect(surface['sessionTitle'], isNot('Artist One - Song One'));
      await sub.cancel();
    }, timeout: const Timeout(Duration(minutes: 2)));

    test('urls and headers never reach the notification', () async {
      await player.setSources([
        RadioSource(
          url: server.url('/secret-path'),
          title: 'Station A',
          headers: const {'X-Frp-Token': 'secret-token-123'},
        ),
      ], autoPlay: true);
      await _until((s) => s.nowPlaying != null);
      final surface = await _surface();
      for (final value in surface.values) {
        expect(value ?? '', isNot(contains('secret')));
        expect(value ?? '', isNot(contains('127.0.0.1')));
      }
    });
  });
}
