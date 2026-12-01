import 'dart:io';

const _repo = 'Sithira/FlutterRadioPlayer';
const _linkBase = 'https://github.com/$_repo/blob/master/';
const _imageBase = 'https://raw.githubusercontent.com/$_repo/master/';
const _notice =
    '<!-- Generated from the root README.md by tool/sync_readme.dart. '
    'Edit the root README and run the script. -->\n\n';

final _markdownLink = RegExp(r'(!?)\[([^\]]*)\]\(([^)\s]+)((?:\s+"[^"]*")?)\)');
final _htmlAttribute = RegExp(r'\b(src|href)="([^"]+)"');

void main() {
  final root = File.fromUri(Platform.script).parent.parent.uri;
  final source = File.fromUri(root.resolve('README.md'));
  final target = File.fromUri(
    root.resolve('packages/flutter_radio_player/README.md'),
  );
  target.writeAsStringSync(_notice + rewrite(source.readAsStringSync()));
}

String rewrite(String markdown) {
  var inFence = false;
  return markdown
      .split('\n')
      .map((line) {
        if (line.trimLeft().startsWith('```')) {
          inFence = !inFence;
          return line;
        }
        return inFence ? line : _rewriteLine(line);
      })
      .join('\n');
}

String _rewriteLine(String line) {
  final withLinks = line.replaceAllMapped(_markdownLink, (match) {
    final isImage = match[1] == '!';
    final target = _absolute(match[3]!, isImage ? _imageBase : _linkBase);
    return '${match[1]}[${match[2]}]($target${match[4]})';
  });
  return withLinks.replaceAllMapped(_htmlAttribute, (match) {
    final isImage = match[1] == 'src';
    final target = _absolute(match[2]!, isImage ? _imageBase : _linkBase);
    return '${match[1]}="$target"';
  });
}

String _absolute(String target, String base) {
  final isExternal =
      target.startsWith('#') ||
      target.startsWith('/') ||
      RegExp(r'^[a-zA-Z][a-zA-Z0-9+.-]*:').hasMatch(target);
  if (isExternal) return target;
  return base + target.replaceFirst(RegExp(r'^(\./)+'), '');
}
