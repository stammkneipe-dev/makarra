import json
import struct
import tempfile
import unittest
import zlib
from pathlib import Path
from unittest.mock import patch

from screenshot_png import validate_png
from watch_screenshots import IOS, TOOL, StateNotReady, capture, owned, prepare, require_state, verify, workspace


def png(method=0, white=True, width=16, height=16):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    rows = []
    for y in range(height):
        if not white:
            row = bytes(width * 3)
        elif method == 0:
            row = bytes([255]) * (width * 3)
        elif method == 1 or (method == 4 and y == 0):
            row = bytes([255]) * 3 + bytes((width - 1) * 3)
        elif method in (2, 4):
            row = bytes([255 if y == 0 else 0]) * (width * 3)
        elif method == 3:
            row = bytes([255 if y == 0 else 128]) * 3 + bytes([128 if y == 0 else 0]) * ((width - 1) * 3)
        else:
            row = bytes(width * 3)
        rows.append(bytes([method]) + row)
    header = struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(b''.join(rows))) + chunk(b'IEND', b'')


class PngTests(unittest.TestCase):
    def test_native_row_filters_decode(self):
        for method in range(5):
            with self.subTest(method=method):
                self.assertEqual(validate_png(png(method), (16, 16)), (16, 16))

    def test_black_frame_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'black/empty'):
            validate_png(png(white=False), (16, 16))

    def test_wrong_device_size_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'do not resize'):
            validate_png(png())

    def test_truncated_and_corrupt_pngs_are_rejected(self):
        with self.assertRaises(ValueError):
            validate_png(png()[:-8], (16, 16))
        data = bytearray(png())
        data[-1] ^= 1
        with self.assertRaisesRegex(ValueError, 'checksum'):
            validate_png(bytes(data), (16, 16))

    def test_unknown_filter_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'row filter'):
            validate_png(png(5), (16, 16))


class OwnershipTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)

    def tearDown(self):
        self.directory.cleanup()

    def test_workspace_refuses_unfamiliar_files(self):
        (self.root / 'user-work.txt').write_text('keep')
        with self.assertRaisesRegex(ValueError, 'empty workspace'):
            workspace(self.root)
        self.assertEqual((self.root / 'user-work.txt').read_text(), 'keep')

    def test_capture_target_has_only_one_standalone_key(self):
        original = {'targets': {'MakarraWatch': {
            'sources': [{'path': 'MakarraWatch'}],
            'settings': {'base': {'PRODUCT_BUNDLE_IDENTIFIER': 'test.watch',
                                  'INFOPLIST_KEY_WKRunsIndependentlyOfCompanionApp': False,
                                  'INFOPLIST_KEY_WKCompanionAppBundleIdentifier': 'test.phone'}},
        }}}
        (self.root / 'base.json').write_text(json.dumps(original))
        with patch('watch_screenshots.run'):
            prepare(self.root)
        spec = json.loads((self.root / 'project.json').read_text())
        settings = spec['targets']['MakarraWatchScreenshots']['settings']['base']
        self.assertTrue(settings['INFOPLIST_KEY_WKWatchOnly'])
        self.assertNotIn('INFOPLIST_KEY_WKRunsIndependentlyOfCompanionApp', settings)
        self.assertNotIn('INFOPLIST_KEY_WKCompanionAppBundleIdentifier', settings)
        self.assertEqual(json.loads((self.root / 'base.json').read_text()), original)

    def test_workspace_can_be_reused_by_same_checkout(self):
        self.assertEqual(workspace(self.root), self.root)
        self.assertEqual(workspace(self.root), self.root)

    def test_workspace_refuses_another_checkout(self):
        (self.root / 'workspace.json').write_text(json.dumps({'tool': TOOL, 'source': '/another/checkout'}))
        with self.assertRaisesRegex(ValueError, 'another tool/checkout'):
            workspace(self.root)

    def test_owned_refuses_a_borrowed_simulator(self):
        identifier = '00000000-0000-0000-0000-000000000001'
        (self.root / 'devices.json').write_text(json.dumps({'tool': TOOL, 'source': str(IOS), 'watch': identifier}))
        inventory = {'devices': {'runtime': [{'udid': identifier, 'name': 'User iPhone', 'state': 'Booted'}]}}
        with patch('watch_screenshots.run', return_value=json.dumps(inventory)):
            with self.assertRaisesRegex(ValueError, 'unowned simulator'):
                owned(self.root)

    def test_all_locales_require_a_reviewed_preview(self):
        from argparse import Namespace
        args = Namespace(all_locales=True, approved_preview=False)
        with patch('watch_screenshots.owned', return_value=({'watch': 'watch'}, {'watch': {'state': 'Booted'}})):
            with self.assertRaisesRegex(ValueError, 'inspect one preview'):
                capture(self.root, args)

    def test_black_frame_retries_one_screenshot_not_the_app_launch(self):
        from argparse import Namespace
        args = Namespace(all_locales=False, approved_preview=False, locale='de-DE', screen='set')
        (self.root / 'build-config.json').write_text(json.dumps({'bundle': 'test.screenshots', 'sourceFingerprint': 'current'}))
        (self.root / 'installed.json').write_text(json.dumps({'watch': 'watch', 'sourceFingerprint': 'current'}))
        shots = []

        def execute(work, command, seconds):
            if command[:3] == ['xcrun', 'simctl', 'io']:
                shots.append(command)
                Path(command[-1]).write_bytes(png(white=len(shots) > 1, width=422, height=514))

        with patch('watch_screenshots.owned', return_value=({'watch': 'watch'}, {'watch': {'state': 'Booted'}})), \
                patch('watch_screenshots.source_fingerprint', return_value='current'), \
                patch('watch_screenshots.recognize', return_value='Erledigt 8 Wdh. 80 kg'), \
                patch('watch_screenshots.run', side_effect=execute) as runner, \
                patch('watch_screenshots.time.sleep'):
            capture(self.root, args)
        self.assertEqual(len(shots), 2)
        self.assertEqual(sum(call.args[1][0] == 'env' for call in runner.call_args_list), 1)

    def test_changed_sources_cannot_capture_an_old_build(self):
        from argparse import Namespace
        args = Namespace(all_locales=False, approved_preview=False, locale='de-DE', screen='set')
        (self.root / 'build-config.json').write_text(json.dumps({'bundle': 'test.screenshots', 'sourceFingerprint': 'old'}))
        with patch('watch_screenshots.owned', return_value=({'watch': 'watch'}, {'watch': {'state': 'Booted'}})), \
                patch('watch_screenshots.source_fingerprint', return_value='new'), \
                patch('watch_screenshots.run') as runner:
            with self.assertRaisesRegex(ValueError, 'sources changed'):
                capture(self.root, args)
        runner.assert_not_called()

    def test_changed_build_cannot_capture_an_old_installation(self):
        from argparse import Namespace
        args = Namespace(all_locales=False, approved_preview=False, locale='de-DE', screen='set')
        (self.root / 'build-config.json').write_text(json.dumps({'bundle': 'test.screenshots', 'sourceFingerprint': 'new'}))
        (self.root / 'installed.json').write_text(json.dumps({'watch': 'watch', 'sourceFingerprint': 'old'}))
        with patch('watch_screenshots.owned', return_value=({'watch': 'watch'}, {'watch': {'state': 'Booted'}})), \
                patch('watch_screenshots.source_fingerprint', return_value='new'), \
                patch('watch_screenshots.run') as runner:
            with self.assertRaisesRegex(ValueError, 'run install'):
                capture(self.root, args)
        runner.assert_not_called()

    def test_incomplete_capture_cannot_validate_as_success(self):
        (self.root / 'latest-capture.json').write_text(json.dumps({'complete': False, 'expectedImages': 12, 'images': []}))
        with self.assertRaisesRegex(ValueError, 'incomplete'):
            verify(self.root)


class StateTests(unittest.TestCase):
    def test_clock_or_loading_screen_is_not_a_capture(self):
        for text in ('', '00:16', 'Makarra Loading'):
            with self.assertRaises(StateNotReady):
                require_state(text, 'de-DE', 'set')

    def test_wrong_language_or_state_is_not_a_capture(self):
        with self.assertRaises(StateNotReady):
            require_state('Done 8 reps 80 kg', 'de-DE', 'set')
        with self.assertRaises(StateNotReady):
            require_state('Hecho 8 rep. 80 kg', 'es-MX', 'done')

    def test_weight_digits_do_not_substitute_for_reps(self):
        with self.assertRaises(StateNotReady):
            require_state('Erledigt 80 kg', 'de-DE', 'set')

    def test_old_finish_on_phone_fallback_is_rejected(self):
        with self.assertRaises(StateNotReady):
            require_state('Alle Sätze erledigt Beende das Training auf dem iPhone', 'de-DE', 'done')

    def test_expected_states_and_wrapped_labels_are_accepted(self):
        require_state('Erledigt\n8 Wdh.\n80 kg', 'de-DE', 'set')
        require_state('Pause 1:14 Uberspringen', 'de-DE', 'rest')
        require_state('All sets done\nEnd workout', 'en-US', 'done')
        require_state('Series listas\nTerminar\nentrenamiento', 'es-MX', 'done')


if __name__ == '__main__':
    unittest.main()
