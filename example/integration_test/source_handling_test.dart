import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';

import 'fixtures/echo_host.dart';
import 'fixtures/icy_server.dart';

const _timeout = Duration(seconds: 30);
const _quiet = Duration(seconds: 3);
const _holdSeconds = int.fromEnvironment('FRP_HOLD_SECONDS');
const _host = MethodChannel('frp_test_host');
const _token = 'x-frp-token';

final Object _androidOnly = Platform.isAndroid
    ? false
    : 'Android notification small icon; iOS has no equivalent setting';

final player = FlutterRadioPlayer.instance;
late IcyServer server;

Future<RadioPlayerState> _until(bool Function(RadioPlayerState s) test) {
  if (test(player.state)) return Future.value(player.state);
  return player.stateStream.firstWhere(test).timeout(_timeout);
}

Future<void> _audible() => _until((s) => s.status == PlaybackStatus.playing);

Future<void> _settle() => Future<void>.delayed(_quiet);

Set<String?> _tokens(IcyServer server, String path) => {
  for (final r in server.requests)
    if (r.path == path) r.headers[_token],
};

Future<String?> _smallIcon() async {
  final deadline = DateTime.now().add(_timeout);
  while (DateTime.now().isBefore(deadline)) {
    final raw = await _host.invokeMapMethod<String, String?>(
      'playerNotification',
    );
    final icon = raw?['smallIcon'];
    if (icon != null) return icon;
    await Future<void>.delayed(const Duration(milliseconds: 200));
  }
  fail('no notification with a small icon');
}

Future<String?> _iconFor(String? name) async {
  await player.setOptions(
    RadioPlayerOptions(android: AndroidOptions(notificationIcon: name)),
  );
  await player.setSources([
    RadioSource(url: server.url('/icon'), title: 'Icon'),
  ], autoPlay: true);
  await _audible();
  final icon = await _smallIcon();
  await player.setSources(const []);
  await Future<void>.delayed(const Duration(milliseconds: 500));
  return icon;
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUp(() async {
    server = await IcyServer.start();
    await player.setOptions(
      const RadioPlayerOptions(
        reconnect: ReconnectPolicy(giveUpAfter: Duration(seconds: 20)),
        ios: IosOptions(allowUnsupportedHeaders: true),
      ),
    );
  });

  tearDown(() async {
    await player.setSources(const []);
    await player.setOptions(const RadioPlayerOptions());
    await server.close();
  });

  group('headers', () {
    test('each source sends its own header and no other source\'s', () async {
      await player.setSources([
        RadioSource(url: server.url('/h0'), headers: const {_token: 'zero'}),
        RadioSource(url: server.url('/h1'), headers: const {_token: 'one'}),
        RadioSource(url: server.url('/h2')),
      ], autoPlay: true);
      await _audible();
      await player.next();
      await _audible();
      await _until((s) => s.currentIndex == 1);
      await player.next();
      await _until((s) => s.currentIndex == 2);
      await _settle();

      expect(_tokens(server, '/h0'), {'zero'});
      expect(_tokens(server, '/h1'), {'one'});
      expect(_tokens(server, '/h2'), {null});
    });

    test('sources sharing a URL keep their own headers', () async {
      await player.setSources([
        RadioSource(
          id: 'a',
          url: server.url('/same'),
          headers: const {_token: 'first'},
        ),
        RadioSource(
          id: 'b',
          url: server.url('/same'),
          headers: const {_token: 'second'},
        ),
      ], autoPlay: true);
      await _audible();
      await _settle();
      expect(_tokens(server, '/same'), {'first'});

      await player.next();
      await _until((s) => s.currentIndex == 1);
      await _audible();
      await _settle();
      expect(
        server.requests.map((r) => r.headers[_token]).toList().last,
        'second',
      );
      expect(_tokens(server, '/same'), {'first', 'second'});
    });

    test('a header change on the current source reconnects with it', () async {
      RadioSource source(String token) => RadioSource(
        id: 'a',
        url: server.url('/change'),
        headers: {_token: token},
      );
      await player.setSources([source('old')], autoPlay: true);
      await _audible();
      final before = server.requests.length;

      await player.setSources([source('new')], autoPlay: true);
      await _audible();
      await _until((s) => s.status == PlaybackStatus.playing);
      await _settle();

      expect(server.requests.length, greaterThan(before));
      expect(server.requests.last.headers[_token], 'new');
    });

    test('a reconnect sends the header again', () async {
      await player.setSources([
        RadioSource(url: server.url('/re'), headers: const {_token: 'again'}),
      ], autoPlay: true);
      await _audible();
      final before = server.requests.length;
      server.dropConnections();
      await _until(
        (s) => s.status == PlaybackStatus.loading && s.error != null,
      );
      await _until(
        (s) => s.status == PlaybackStatus.playing && s.error == null,
      );

      expect(server.requests.length, greaterThan(before));
      expect(_tokens(server, '/re'), {'again'});
    });

    test('headers reach redirect targets and HLS segments', () async {
      final a = await EchoHost.start();
      final b = await EchoHost.start();
      addTearDown(() async {
        await a.close();
        await b.close();
      });
      const headers = {
        _token: 'echo',
        'User-Agent': 'FrpAgent/1.0',
        'Cookie': 'sid=1',
      };

      await player.setSources([
        RadioSource(
          id: 'redirect',
          url: a.url('/redirect?to=${b.url('/stream', host: 'localhost')}'),
          headers: headers,
        ),
        RadioSource(
          id: 'hls',
          url: a.url('/hls/master.m3u8'),
          headers: headers,
        ),
      ], autoPlay: true);
      await _audible();
      await _settle();
      // AVPlayer opens with a `Range: bytes=0-1` probe, then reopens.
      if (Platform.isIOS) {
        expect(a.requests.map((r) => r.path).toSet(), {'/redirect'});
        expect(b.requests.map((r) => r.path).toSet(), {'/stream'});
      } else {
        expect(a.requests.map((r) => r.path), ['/redirect']);
        expect(b.requests.map((r) => r.path), ['/stream']);
      }
      for (final r in [...a.requests, ...b.requests]) {
        expect(r.headers[_token], 'echo', reason: r.path);
        expect(r.headers['user-agent'], 'FrpAgent/1.0', reason: r.path);
        expect(r.headers['cookie'], 'sid=1', reason: r.path);
      }

      a.requests.clear();
      await player.next();
      await _until((s) => s.currentIndex == 1);
      await _audible();
      await _settle();
      final paths = a.requests.map((r) => r.path).toSet();
      expect(paths, containsAll(['/hls/master.m3u8', '/hls/media.m3u8']));
      expect(paths.any((p) => p.startsWith('/hls/seg')), isTrue);
      for (final r in a.requests) {
        expect(r.headers[_token], 'echo', reason: r.path);
        expect(r.headers['user-agent'], 'FrpAgent/1.0', reason: r.path);
      }
    });

    test('iOS sends only the documented headers unless opted in', () async {
      const headers = {
        _token: 'secret',
        'User-Agent': 'FrpAgent/1.0',
        'Cookie': 'sid=1',
      };
      Future<IcyRequest> firstRequest(String path) async {
        await player.setSources([
          RadioSource(url: server.url(path), headers: headers),
        ], autoPlay: true);
        await _audible();
        await _settle();
        return server.requests.firstWhere((r) => r.path == path);
      }

      await player.setOptions(const RadioPlayerOptions());
      final without = await firstRequest('/ios-off');
      expect(without.headers['user-agent'], contains('FrpAgent/1.0'));
      expect(without.headers['cookie'], contains('sid=1'));
      expect(without.headers[_token], isNull);

      await player.setOptions(
        const RadioPlayerOptions(
          ios: IosOptions(allowUnsupportedHeaders: true),
        ),
      );
      final withOptIn = await firstRequest('/ios-on');
      expect(withOptIn.headers['user-agent'], contains('FrpAgent/1.0'));
      expect(withOptIn.headers['cookie'], contains('sid=1'));
      expect(withOptIn.headers[_token], 'secret');
    }, skip: !Platform.isIOS);

    test(
      'hold for dumpsys',
      () async {
        await player.setSources([
          RadioSource(
            url: server.url('/secret-path-marker'),
            title: 'Hold',
            headers: const {_token: 'secret-header-marker'},
          ),
        ], autoPlay: true);
        await _audible();
        // ignore: avoid_print
        print('FRP HOLDING');
        await Future<void>.delayed(const Duration(seconds: _holdSeconds));
      },
      skip: _holdSeconds == 0,
      timeout: const Timeout(Duration(minutes: 5)),
    );
  });

  group('invalid sources', () {
    test(
      'an invalid URL is invalidSource without a request or a retry',
      () async {
        await player.setSources([
          const RadioSource(url: 'not a url', title: 'Bad'),
          RadioSource(url: server.url('/good'), title: 'Good'),
        ], autoPlay: true);
        final state = await _until((s) => s.status == PlaybackStatus.error);
        expect(state.error?.code, RadioPlayerErrorCode.invalidSource);
        await _settle();
        expect(player.state.status, PlaybackStatus.error);
        expect(player.state.error?.code, RadioPlayerErrorCode.invalidSource);
        expect(server.requestCount, 0);
      },
    );

    test('the next source still plays after an invalid one', () async {
      await player.setSources([
        const RadioSource(url: 'not a url', title: 'Bad'),
        RadioSource(url: server.url('/good'), title: 'Good'),
      ], autoPlay: true);
      await _until((s) => s.status == PlaybackStatus.error);

      await player.next();
      await player.play();
      await _audible();
      expect(player.state.currentIndex, 1);
      expect(player.state.error, isNull);
      expect(server.requests.map((r) => r.path), everyElement('/good'));
    });

    test(
      'play(index) and previous() onto an invalid source fail the same way',
      () async {
        await player.setSources(
          [
            const RadioSource(url: 'ftp://example.test/s', title: 'Bad'),
            RadioSource(url: server.url('/good'), title: 'Good'),
          ],
          initialIndex: 1,
          autoPlay: true,
        );
        await _audible();

        await player.previous();
        var state = await _until((s) => s.status == PlaybackStatus.error);
        expect(state.error?.code, RadioPlayerErrorCode.invalidSource);

        await player.play(index: 1);
        await _audible();
        await player.play(index: 0);
        state = await _until((s) => s.status == PlaybackStatus.error);
        expect(state.error?.code, RadioPlayerErrorCode.invalidSource);
        await player.play(index: 1);
        await _audible();
      },
    );
  });

  group('notification icon', () {
    test('the bundled icon is the default', () async {
      expect(await _iconFor(null), 'ic_radio_notification');
    }, skip: _androidOnly);

    test('a drawable named in the options is used', () async {
      expect(await _iconFor('ic_test_station'), 'ic_test_station');
    }, skip: _androidOnly);

    test('a mipmap is used when no drawable has the name', () async {
      expect(await _iconFor('ic_launcher'), 'ic_launcher');
    }, skip: _androidOnly);

    test('an unknown name falls back to the bundled icon', () async {
      expect(await _iconFor('no_such_icon'), 'ic_radio_notification');
    }, skip: _androidOnly);

    test('changing the icon while playing updates the notification', () async {
      await player.setSources([
        RadioSource(url: server.url('/icon'), title: 'Icon'),
      ], autoPlay: true);
      await _audible();
      expect(await _smallIcon(), 'ic_radio_notification');

      await player.setOptions(
        const RadioPlayerOptions(
          android: AndroidOptions(notificationIcon: 'ic_test_station'),
        ),
      );
      final deadline = DateTime.now().add(const Duration(seconds: 10));
      String? icon;
      while (DateTime.now().isBefore(deadline)) {
        icon = await _smallIcon();
        if (icon == 'ic_test_station') break;
        await Future<void>.delayed(const Duration(milliseconds: 300));
      }
      expect(icon, 'ic_test_station');
    }, skip: _androidOnly);
  });
}
