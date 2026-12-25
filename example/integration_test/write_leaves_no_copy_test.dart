import 'dart:io';

import 'package:file_picker_writable/file_picker_writable.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';

const _authority =
    'codeux.design.filepicker.file_picker_writable_example.testdocuments';

/// Android only: writes documents of the debug build's
/// `TestDocumentsProvider`, so no picker is involved.
void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  late Directory cache;
  late Directory sources;
  late Directory documents;

  setUp(() async {
    cache = await getTemporaryDirectory();
    final support = await getApplicationSupportDirectory();
    sources = await support.createTemp('sources');
    // Where TestDocumentsProvider keeps its documents.
    documents = Directory(path.join(support.path, 'test-documents'));
  });

  tearDown(() async {
    await sources.delete(recursive: true);
  });

  Set<String> copiesOf(String name) => {
    for (final entry in cache.listSync()) ...[
      if (path.basename(entry.path).startsWith(name)) ...[entry.path],
    ],
  };

  Future<File> sourceOf(Uint8List bytes) =>
      File(path.join(sources.path, 'source')).writeAsBytes(bytes, flush: true);

  Future<Uint8List> storedAs(String name) =>
      File(path.join(documents.path, name)).readAsBytes();

  testWidgets('writing leaves no copy in the cache directory', (_) async {
    const name = 'kept.kdbx';
    const identifier = 'content://$_authority/$name';
    final before = copiesOf(name);
    // Longer than the read buffer, then shorter than the version before.
    for (final length in [300000, 1009, 0]) {
      final bytes = Uint8List.fromList(
        List.generate(length, (index) => index % 251),
      );
      final source = await sourceOf(bytes);
      final info = await FilePickerWritable().writeFileWithIdentifier(
        identifier,
        source,
      );
      expect(info.identifier, identifier);
      expect(info.fileName, name);
      expect(await source.readAsBytes(), bytes, reason: 'source is untouched');
      expect(await storedAs(name), bytes);
    }
    expect(copiesOf(name).difference(before), isEmpty);
  }, skip: !Platform.isAndroid);

  testWidgets('writing fails when the document cannot be read back', (_) async {
    const name = 'lost.kdbx';
    final before = copiesOf(name);
    final leftover = File(path.join(documents.path, name));
    if (leftover.existsSync()) {
      await leftover.delete();
    }
    final source = await sourceOf(Uint8List.fromList([1, 2, 3]));
    await expectLater(
      FilePickerWritable().writeFileWithIdentifier(
        'content://$_authority/$name',
        source,
      ),
      throwsA(isA<PlatformException>()),
    );
    expect(await storedAs(name), [1, 2, 3], reason: 'only reading failed');
    expect(await source.readAsBytes(), [1, 2, 3]);
    expect(copiesOf(name).difference(before), isEmpty);
  }, skip: !Platform.isAndroid);
}
