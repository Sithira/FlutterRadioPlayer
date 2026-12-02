import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_radio_player/flutter_radio_player.dart';

const _storeChannel = MethodChannel('frp_example_store');
const _fileName = 'radio_player_restore.json';
const _formatVersion = 1;

class RestoreStore {
  RestoreStore({Future<String?> Function()? directory})
    : _directory = directory ?? _hostDirectory;

  final Future<String?> Function() _directory;
  Future<void> _pending = Future.value();
  String? _lastWritten;

  static Future<String?> _hostDirectory() =>
      _storeChannel.invokeMethod<String>('directory');

  static String? encode(RadioPlayerState state) {
    final index = state.currentIndex;
    if (state.sources.isEmpty || index == null) return null;
    return jsonEncode({
      'version': _formatVersion,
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
  }

  StreamSubscription<RadioPlayerState> follow(
    Stream<RadioPlayerState> states,
  ) => states.listen(save);

  Future<void> save(RadioPlayerState state) {
    final json = encode(state);
    if (json == null || json == _lastWritten) return _pending;
    _lastWritten = json;
    return _pending = _pending.then((_) => _write(json));
  }

  Future<void> _write(String json) async {
    try {
      final directory = await _directory();
      if (directory == null) return;
      final target = File('$directory/$_fileName');
      final scratch = File('${target.path}.tmp');
      await scratch.writeAsString(json, flush: true);
      await scratch.rename(target.path);
    } on Exception {
      _lastWritten = null;
    }
  }
}
