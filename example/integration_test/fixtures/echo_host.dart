import 'dart:async';
import 'dart:io';
import 'dart:typed_data';

class EchoRequest {
  EchoRequest(this.path, this.headers);

  final String path;

  /// Request headers with lower-case names.
  final Map<String, String> headers;
}

/// Minimal HTTP host for header tests: an endless stream, redirects and a
/// short HLS playlist. Records every request it receives.
class EchoHost {
  EchoHost._(this._server);

  static final Uint8List _frame = Uint8List(417)
    ..[0] = 0xFF
    ..[1] = 0xFB
    ..[2] = 0x90
    ..[3] = 0xC4;

  final HttpServer _server;
  final List<EchoRequest> requests = [];
  final List<Socket> _sockets = [];

  static Future<EchoHost> start() async {
    final host = EchoHost._(
      await HttpServer.bind(InternetAddress.loopbackIPv4, 0),
    );
    host._server.listen(host._handle);
    return host;
  }

  int get port => _server.port;

  String url(String path, {String host = '127.0.0.1'}) =>
      'http://$host:$port$path';

  Future<void> close() async {
    for (final socket in _sockets) {
      socket.destroy();
    }
    await _server.close(force: true);
  }

  Future<void> _handle(HttpRequest request) async {
    final headers = <String, String>{};
    request.headers.forEach((name, values) {
      headers[name.toLowerCase()] = values.join(', ');
    });
    requests.add(EchoRequest(request.uri.path, headers));
    final path = request.uri.path;
    final response = request.response;
    if (path == '/redirect') {
      response
        ..statusCode = HttpStatus.found
        ..headers.set('location', request.uri.queryParameters['to']!);
      await response.close();
    } else if (path == '/stream') {
      await _stream(response);
    } else if (path == '/hls/master.m3u8') {
      response.headers.contentType = ContentType(
        'application',
        'vnd.apple.mpegurl',
      );
      response.write(
        '#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.34"\n'
        'media.m3u8\n',
      );
      await response.close();
    } else if (path == '/hls/media.m3u8') {
      response.headers.contentType = ContentType(
        'application',
        'vnd.apple.mpegurl',
      );
      final playlist = StringBuffer(
        '#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n'
        '#EXT-X-MEDIA-SEQUENCE:0\n',
      );
      for (var i = 0; i < 6; i++) {
        playlist.write('#EXTINF:2.0,\nseg$i.mp3\n');
      }
      playlist.write('#EXT-X-ENDLIST\n');
      response.write(playlist);
      await response.close();
    } else if (path.startsWith('/hls/seg')) {
      response.headers.contentType = ContentType('audio', 'mpeg');
      final bytes = BytesBuilder();
      for (var i = 0; i < 76; i++) {
        bytes.add(_frame);
      }
      response.add(bytes.takeBytes());
      await response.close();
    } else {
      response.statusCode = HttpStatus.notFound;
      await response.close();
    }
  }

  Future<void> _stream(HttpResponse response) async {
    response
      ..statusCode = HttpStatus.ok
      ..persistentConnection = false
      ..contentLength = -1;
    response.headers
      ..chunkedTransferEncoding = false
      ..contentType = ContentType('audio', 'mpeg');
    final socket = await response.detachSocket();
    _sockets.add(socket);
    var open = true;
    unawaited(
      socket.done.then((_) => open = false, onError: (_) => open = false),
    );
    while (open) {
      final chunk = BytesBuilder();
      for (var i = 0; i < 4; i++) {
        chunk.add(_frame);
      }
      try {
        socket.add(chunk.takeBytes());
        await socket.flush();
      } catch (_) {
        break;
      }
      await Future<void>.delayed(const Duration(milliseconds: 100));
    }
  }
}
