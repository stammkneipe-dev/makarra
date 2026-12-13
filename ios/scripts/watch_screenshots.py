"""Render-only Watch screenshots. No account, Health, connectivity, upload or submission."""

import argparse
import hashlib
import json
import time
import uuid
import unicodedata
from pathlib import Path

from screenshot_png import EmptyFrame, validate_png
from watch_capture import CaptureCoordinator

IOS = Path(__file__).resolve().parents[1]
TOOL = 'makarra-watch-screenshots-v1'
TARGET = 'MakarraWatchScreenshots'
LOCALES = {'de-DE': ('de', 'de_DE'), 'en-US': ('en', 'en_US'), 'es-ES': ('es', 'es_ES'), 'es-MX': ('es', 'es_MX')}
SCREENS = {'set': 1, 'rest': 2, 'done': 3}
WATCH_TYPE = 'com.apple.CoreSimulator.SimDeviceType.Apple-Watch-Ultra-3-49mm'
PHONE_TYPE = 'com.apple.CoreSimulator.SimDeviceType.iPhone-17'


class StateNotReady(ValueError):
    pass


def normalized(text):
    decomposed = unicodedata.normalize('NFKD', text.casefold())
    return ' '.join(''.join(character for character in decomposed if not unicodedata.combining(character)).split())


def require_state(text, locale, screen):
    phrases = {
        'de': {'set': ['Erledigt', '8 Wdh', '80 kg'], 'rest': ['Pause', 'Überspringen'], 'done': ['Alle Sätze erledigt', 'Training beenden']},
        'en': {'set': ['Done', '8 reps', '80 kg'], 'rest': ['Rest', 'Skip'], 'done': ['All sets done', 'End workout']},
        'es': {'set': ['Hecho', '8 rep', '80 kg'], 'rest': ['Descanso', 'Omitir'], 'done': ['Series listas', 'Terminar entrenamiento']},
    }
    content = normalized(text)
    if any(normalized(phrase) not in content for phrase in phrases[locale[:2]][screen]):
        raise StateNotReady('expected localized Watch state is not visible; loading/clock alone is not a screenshot')


def recognize(work, file, locale):
    language = {'de': 'de-DE', 'en': 'en-US', 'es': 'es-ES'}[locale[:2]]
    return run(work, ['swift', str(IOS / 'scripts/screenshot_text.swift'), str(file), language])


def workspace(path):
    marker = path / 'workspace.json'
    identity = {'tool': TOOL, 'source': str(IOS)}
    if marker.exists():
        if json.loads(marker.read_text()) != identity:
            raise ValueError('workspace belongs to another tool/checkout')
    else:
        if path.exists() and any(path.iterdir()):
            raise ValueError('choose an empty workspace')
        path.mkdir(parents=True, exist_ok=True)
        marker.write_text(json.dumps(identity, indent=2))
    return path


def run(work, command, seconds=30):
    with CaptureCoordinator(IOS, work, seconds) as capture:
        capture.setup('command', command)
        return (capture.stage / 'command.log').read_text()


def read(work, name):
    return json.loads((work / name).read_text())


def write(work, name, value):
    (work / name).write_text(json.dumps(value, indent=2))


def source_fingerprint(work):
    spec = read(work, 'project.json')
    files = {IOS / 'project.yml'}
    for source in spec['targets'][TARGET]['sources']:
        path = Path(source['path'])
        if path.is_dir():
            files.update(item for item in path.rglob('*') if item.is_file())
        else:
            files.add(path)
    digest = hashlib.sha256()
    digest.update(json.dumps(spec, sort_keys=True).encode())
    for file in sorted(files):
        digest.update(str(file.relative_to(IOS)).encode() + b'\0')
        digest.update(hashlib.sha256(file.read_bytes()).digest())
    return digest.hexdigest()


def prepare(work):
    base = work / 'base.json'
    run(work, ['xcodegen', 'dump', '--spec', str(IOS / 'project.yml'), '--type', 'json', '--file', str(base), '--no-env', '--quiet'])
    spec = json.loads(base.read_text())
    target = spec['targets']['MakarraWatch']
    for source in target['sources']:
        source['path'] = str(IOS / source['path'])
        if Path(source['path']).name == 'MakarraWatch':
            source['excludes'] = [*source.get('excludes', []), 'App/MakarraWatchApp.swift']
    target['sources'].append({'path': str(IOS / 'Screenshots/WatchScreenshotApp.swift')})
    settings = target['settings']['base']
    settings['PRODUCT_BUNDLE_IDENTIFIER'] += '.screenshots'
    settings['SKIP_INSTALL'] = False
    settings['SWIFT_EMIT_LOC_STRINGS'] = False
    settings.pop('INFOPLIST_KEY_WKRunsIndependentlyOfCompanionApp', None)
    settings['INFOPLIST_KEY_WKWatchOnly'] = True
    settings.pop('INFOPLIST_KEY_WKCompanionAppBundleIdentifier', None)
    for key in ('INFOPLIST_FILE', 'CODE_SIGN_ENTITLEMENTS'):
        if key in settings:
            settings[key] = str(IOS / settings[key])
    spec['name'] = TARGET
    spec['targets'] = {TARGET: target}
    spec['schemes'] = {TARGET: {'build': {'targets': {TARGET: 'all'}}}}
    write(work, 'project.json', spec)
    run(work, ['xcodegen', 'generate', '--spec', str(work / 'project.json'), '--project', str(work)])
    write(work, 'build-config.json', {'bundle': settings['PRODUCT_BUNDLE_IDENTIFIER']})
    print('Prepared render-only target using the production views/model')


def build(work):
    prepare(work)
    fingerprint = source_fingerprint(work)
    run(work, ['xcodebuild', 'build', '-project', str(work / (TARGET + '.xcodeproj')), '-scheme', TARGET,
               '-configuration', 'Debug', '-destination', 'generic/platform=watchOS Simulator',
               '-derivedDataPath', str(work / 'derived'), '-quiet', 'CODE_SIGNING_ALLOWED=NO'], 120)
    if source_fingerprint(work) != fingerprint:
        raise ValueError('sources changed during build; build again before capturing')
    config = read(work, 'build-config.json')
    config['sourceFingerprint'] = fingerprint
    write(work, 'build-config.json', config)
    print('Build passed')


def create(work, watch_type):
    if (work / 'devices.json').exists():
        raise ValueError('owned devices already exist; use boot or cleanup --remove-devices')
    runtimes = json.loads(run(work, ['xcrun', 'simctl', 'list', 'runtimes', '--json']))['runtimes']
    devices = {'tool': TOOL, 'source': str(IOS)}
    suffix = uuid.uuid4().hex[:8]
    for role, platform, device_type in [('phone', 'iOS', PHONE_TYPE), ('watch', 'watchOS', watch_type)]:
        available = [r for r in runtimes if r.get('platform') == platform and r.get('isAvailable') and
                     any(t['identifier'] == device_type for t in r.get('supportedDeviceTypes', []))]
        if not available:
            raise ValueError('no available runtime for ' + device_type)
        runtime = max(available, key=lambda r: tuple(int(p) for p in r['version'].split('.')))['identifier']
        identifier = run(work, ['xcrun', 'simctl', 'create', f'Makarra Screenshot {role} {suffix}', device_type, runtime]).strip()
        devices[role] = str(uuid.UUID(identifier))
        write(work, 'devices.json', devices)
    devices['pair'] = run(work, ['xcrun', 'simctl', 'pair', devices['watch'], devices['phone']]).strip()
    write(work, 'devices.json', devices)
    print('Created owned Ultra/phone pair; the phone does not need to boot')


def owned(work):
    manifest = read(work, 'devices.json')
    if manifest.get('tool') != TOOL or manifest.get('source') != str(IOS):
        raise ValueError('device manifest belongs to another tool/checkout')
    inventory = json.loads(run(work, ['xcrun', 'simctl', 'list', 'devices', '--json']))['devices']
    devices = {d['udid'].lower(): d for group in inventory.values() for d in group}
    for role in ('phone', 'watch'):
        if role in manifest:
            identifier = str(uuid.UUID(manifest[role]))
            if identifier not in devices or not devices[identifier]['name'].startswith('Makarra Screenshot '):
                raise ValueError('refusing to use an unowned simulator')
    return manifest, devices


def boot(work):
    devices, inventory = owned(work)
    watch = devices['watch']
    if inventory[watch.lower()]['state'] != 'Booted':
        run(work, ['xcrun', 'simctl', 'boot', watch])
    run(work, ['xcrun', 'simctl', 'bootstatus', watch, '-b'], 120)
    print('Watch ready. No phone boot, login or Health request needed')


def install(work):
    devices, _ = owned(work)
    config = read(work, 'build-config.json')
    if config.get('sourceFingerprint') != source_fingerprint(work):
        raise ValueError('run build before installing changed sources')
    app = work / 'derived/Build/Products/Debug-watchsimulator' / (TARGET + '.app')
    run(work, ['xcrun', 'simctl', 'install', devices['watch'], str(app)], 120)
    write(work, 'installed.json', {'watch': devices['watch'], 'sourceFingerprint': config['sourceFingerprint']})
    print('Render-only app installed')


def capture(work, args):
    devices, inventory = owned(work)
    if inventory[devices['watch'].lower()]['state'] != 'Booted':
        raise ValueError('run boot before capture')
    if args.all_locales and not args.approved_preview:
        raise ValueError('inspect one preview, then pass --approved-preview')
    config = read(work, 'build-config.json')
    fingerprint = source_fingerprint(work)
    if config.get('sourceFingerprint') != fingerprint:
        raise ValueError('sources changed or build missing; run prepare/build before capturing')
    installed = read(work, 'installed.json') if (work / 'installed.json').exists() else {}
    if installed != {'watch': devices['watch'], 'sourceFingerprint': fingerprint}:
        raise ValueError('run install for this build and owned Watch before capturing')
    choices = [(locale, screen) for locale in LOCALES for screen in SCREENS] if args.all_locales else [(args.locale, args.screen)]
    output = work / 'captures' / (time.strftime('%Y%m%d-%H%M%S') + '-' + uuid.uuid4().hex[:6])
    output.mkdir(parents=True)
    manifest = {'mode': 'render-only demo snapshots; not a sync proof', 'source': str(IOS),
                'sourceFingerprint': fingerprint, 'complete': False, 'expectedImages': len(choices), 'images': []}
    write(work, 'latest-capture.json', manifest)
    deadline = time.monotonic() + 90
    for locale, screen in choices:
        language, region = LOCALES[locale]
        prefix = ['env', 'SIMCTL_CHILD_MAKARRA_SHOT_LOCALE=' + locale, 'SIMCTL_CHILD_MAKARRA_SHOT_SCREEN=' + screen]
        command = ['xcrun', 'simctl', 'launch', '--terminate-running-process', devices['watch'], config['bundle'],
                   '-AppleLanguages', '(' + language + ')', '-AppleLocale', region]
        run(work, prefix + command, min(30, deadline - time.monotonic()))
        time.sleep(1)
        file = output / locale / f'watch-{SCREENS[screen]:02d}.png'
        file.parent.mkdir(exist_ok=True)
        screenshot = ['xcrun', 'simctl', 'io', devices['watch'], 'screenshot', str(file)]
        run(work, screenshot, min(30, deadline - time.monotonic()))
        data = file.read_bytes()
        try:
            validate_png(data)
            require_state(recognize(work, file, locale), locale, screen)
        except (EmptyFrame, StateNotReady):
            time.sleep(1)
            run(work, screenshot, min(30, deadline - time.monotonic()))
            data = file.read_bytes()
            validate_png(data)
            require_state(recognize(work, file, locale), locale, screen)
        manifest['images'].append({'locale': locale, 'screen': screen, 'file': str(file), 'sha256': hashlib.sha256(data).hexdigest()})
        write(output, 'manifest.json', manifest)
        write(work, 'latest-capture.json', manifest)
        print(locale, screen, file)
    manifest['complete'] = True
    write(output, 'manifest.json', manifest)
    write(work, 'latest-capture.json', manifest)
    print('Review the native clock, locale and UI state before upload. No image edits made')


def verify(work):
    manifest = read(work, 'latest-capture.json')
    if manifest.get('complete') is not True or not manifest['images'] or len(manifest['images']) != manifest['expectedImages']:
        raise ValueError('latest capture is incomplete; do not upload an older successful batch')
    for image in manifest['images']:
        file = Path(image['file'])
        if not file.is_relative_to(work / 'captures'):
            raise ValueError('capture is outside this workspace')
        data = file.read_bytes()
        validate_png(data)
        require_state(recognize(work, file, image['locale']), image['locale'], image['screen'])
        if hashlib.sha256(data).hexdigest() != image['sha256']:
            raise ValueError('capture changed after creation')
    print('Verified PNG dimensions, non-black pixels and checksums:', len(manifest['images']))


def cleanup(work, remove):
    devices, inventory = owned(work)
    for role in ('watch', 'phone'):
        if role not in devices:
            continue
        identifier = devices[role]
        if inventory[identifier.lower()]['state'] == 'Booted':
            run(work, ['xcrun', 'simctl', 'shutdown', identifier])
        if remove:
            run(work, ['xcrun', 'simctl', 'delete', identifier])
    if remove:
        (work / 'devices.json').unlink()
    print('Owned devices cleaned; captures/builds retained')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--work-dir', type=Path, default=IOS / '.screenshots/watch')
    parser.add_argument('command', choices=['prepare', 'build', 'create', 'boot', 'install', 'capture', 'verify', 'cleanup'])
    parser.add_argument('--watch-type', default=WATCH_TYPE)
    parser.add_argument('--locale', choices=LOCALES, default='de-DE')
    parser.add_argument('--screen', choices=SCREENS, default='set')
    parser.add_argument('--all-locales', action='store_true')
    parser.add_argument('--approved-preview', action='store_true')
    parser.add_argument('--remove-devices', action='store_true')
    args = parser.parse_args()
    work = workspace(args.work_dir.expanduser().resolve())
    try:
        if args.command == 'create': create(work, args.watch_type)
        elif args.command == 'capture': capture(work, args)
        elif args.command == 'cleanup': cleanup(work, args.remove_devices)
        else: {'prepare': prepare, 'build': build, 'boot': boot, 'install': install, 'verify': verify}[args.command](work)
    except BaseException:
        if args.command in ('boot', 'install', 'capture') and (work / 'devices.json').exists():
            try:
                cleanup(work, False)
            except Exception as error:
                print('Owned-device cleanup failed:', type(error).__name__)
        raise


if __name__ == '__main__':
    main()
