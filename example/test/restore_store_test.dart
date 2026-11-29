import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter_radio_player_example/restore_store.dart';

void main() {
  late Directory directory;
  late RestoreStore store;
  late File file;

  const secret = 'Bearer s3cret-token';
  const state = RadioPlayerState(
    sources: [
      RadioSource(url: 'https://a.example/s', title: 'Alpha'),
      RadioSource(
        id: 'b',
        url: 'https://b.example/s?x=1',
        title: 'Beta',
        artwork: 'images/b.png',
        headers: {'Authorization': secret},
      ),
    ],
    currentIndex: 1,
  );

  setUp(() {
    directory = Directory.systemTemp.createTempSync('restore_store_test');
    file = File('${directory.path}/radio_player_restore.json');
    store = RestoreStore(directory: () async => directory.path);
  });

  tearDown(() => directory.deleteSync(recursive: true));

  test('writes id, url, title, artwork and the current index', () async {
    await store.save(state);

    final json = jsonDecode(file.readAsStringSync()) as Map<String, Object?>;
    expect(json['version'], 1);
    expect(json['currentIndex'], 1);
    expect(json['sources'], [
      {
        'id': 'https://a.example/s',
        'url': 'https://a.example/s',
        'title': 'Alpha',
      },
      {
        'id': 'b',
        'url': 'https://b.example/s?x=1',
        'title': 'Beta',
        'artwork': 'images/b.png',
      },
    ]);
  });

  test('never writes a header value or name', () async {
    await store.save(state);

    final text = file.readAsStringSync();
    expect(text, isNot(contains(secret)));
    expect(text.toLowerCase(), isNot(contains('authorization')));
    expect(text, isNot(contains('headers')));
  });

  test('leaves no scratch file and replaces the previous content', () async {
    await store.save(state);
    await store.save(state.copyWith(currentIndex: 0));

    expect(directory.listSync().map((e) => e.path.split('/').last), [
      'radio_player_restore.json',
    ]);
    expect(
      (jsonDecode(file.readAsStringSync())
          as Map<String, Object?>)['currentIndex'],
      0,
    );
  });

  test('an empty list or no current index writes nothing', () async {
    await store.save(const RadioPlayerState());
    await store.save(state.copyWith(currentIndex: null));

    expect(file.existsSync(), isFalse);
  });

  test('a store that cannot write does not throw', () async {
    final broken = RestoreStore(
      directory: () async => '${directory.path}/missing',
    );
    await broken.save(state);
    await RestoreStore(directory: () async => null).save(state);
    await RestoreStore(directory: () => throw MissingPluginException())
        .save(state);
  });
}
