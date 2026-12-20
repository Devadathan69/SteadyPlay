#!/usr/bin/env python3
"""Check the unified app on an unlocked Android emulator; optionally install an APK first."""

import argparse
import re
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path


PACKAGE = 'dev.steadyplay'
HOME = PACKAGE + '.HomeActivity'
RANGE = PACKAGE + '.rangelab.RangeActivity'
MAIN_LAUNCHER = ('-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-p', PACKAGE)


def bounds(node):
    match = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
    if match:
        left, top, right, bottom = map(int, match.groups())
        if right > left and bottom > top:
            return left, top, right, bottom


def check(serial, apk):
    def adb(*args, timeout=60):
        result = subprocess.run(['adb', '-s', serial, *map(str, args)], capture_output=True,
                                encoding='utf-8', errors='replace', timeout=timeout)
        if result.returncode:
            raise RuntimeError(f'adb {args}: {result.stderr.strip()} {result.stdout.strip()}')
        return result.stdout.strip()

    def shell(*args):
        return adb('shell', *args)

    def focused(expected):
        deadline = time.monotonic() + 30
        while True:
            dump = shell('dumpsys', 'window')
            windows = re.findall(r'\bmCurrentFocus=([^\n]+)', dump)
            if any(re.search(r'\bu\d+ ' + re.escape(PACKAGE) + '/(?:' + re.escape(PACKAGE) + ')?'
                             + re.escape(expected[len(PACKAGE):]) + r'\}', window) for window in windows):
                return
            if time.monotonic() >= deadline:
                raise RuntimeError(f'expected focused {expected}, saw {windows}')
            time.sleep(.25)

    # A private file per dump avoids stale XML even when uiautomator exits 0 on error.
    def tree():
        path = f'/data/local/tmp/steadyplay-{uuid.uuid4().hex}.xml'
        output = shell(f'trap "rm -f {path}" EXIT; uiautomator dump {path} >/dev/null && cat {path}')
        return ET.fromstring(output)

    def accept_fullscreen_tip():
        root = tree()
        if any(n.get('resource-id') == 'com.android.systemui:id/immersive_cling_title' for n in root.iter('node')):
            ok = next(n for n in root.iter('node') if n.get('resource-id') == 'com.android.systemui:id/ok')
            x1, y1, x2, y2 = bounds(ok)
            tap((x1+x2)/2, (y1+y2)/2)
            focused(RANGE)
            return tree()
        return root

    def app_bounds(root):
        for node in root.iter('node'):
            box = bounds(node)
            if node.get('package') == PACKAGE and box:
                return box
        raise RuntimeError('no visible SteadyPlay window (is the emulator unlocked?)')

    def tap(x, y):
        shell('input', 'tap', round(x), round(y))

    def open_from_home(label, expected):
        focused(HOME)
        for attempt in range(5):
            root = tree()
            for node in root.iter('node'):
                if (node.get('package') != PACKAGE or node.get('clickable') != 'true'
                        or node.get('enabled') != 'true' or not bounds(node)):
                    continue
                if any(re.match(re.escape(label) + r'(?:\s|$)', node.get(attr, ''))
                       for attr in ('text', 'content-desc')):
                    x1, y1, x2, y2 = bounds(node)
                    tap((x1 + x2) / 2, (y1 + y2) / 2)
                    focused(expected)
                    print(f'  {label} → {expected}', flush=True)
                    return
            # Home is scrollable on short displays. Search both directions.
            x1, y1, x2, y2 = app_bounds(root)
            x = (x1 + x2) // 2
            a, b = y1 + (y2-y1)//5, y2 - (y2-y1)//5
            start, end = (b, a) if attempt < 2 else (a, b)
            shell('input', 'swipe', x, start, x, end, 350)
        raise RuntimeError(f'no visible, enabled, clickable Home control labelled {label!r}')

    def back_to_home(expected):
        focused(expected)
        shell('input', 'keyevent', 'KEYCODE_BACK')
        focused(HOME)
        print('  Android Back → HomeActivity', flush=True)

    if shell('getprop', 'ro.kernel.qemu') != '1' and shell('getprop', 'ro.boot.qemu') != '1':
        raise RuntimeError(f'{serial} is not an Android emulator')
    if apk:
        output = adb('install', '-r', apk, timeout=120)
        if 'Success' not in output.splitlines():
            raise RuntimeError(f'install failed: {output}')
    launchers = shell('cmd', 'package', 'query-activities', '--components', *MAIN_LAUNCHER).splitlines()
    if launchers not in ([PACKAGE + '/.HomeActivity'], [PACKAGE + '/' + HOME]):
        raise RuntimeError(f'expected exactly one MAIN/LAUNCHER (HomeActivity), saw {launchers}')
    shell('am', 'force-stop', PACKAGE)
    # Android launchers start the component returned by the package query explicitly.
    shell('am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c',
          'android.intent.category.LAUNCHER', '-n', launchers[0])
    focused(HOME)
    print('  Single MAIN/LAUNCHER → HomeActivity', flush=True)

    open_from_home('Play', RANGE)
    accept_fullscreen_tip()
    back_to_home(RANGE)
    open_from_home('Play', RANGE)
    root = accept_fullscreen_tip()
    if any('OpenGL ES 3.0' in n.get('text', '') for n in root.iter('node')):
        raise RuntimeError('Range Lab requires an emulator with OpenGL ES 3.0')
    left, top, right, bottom = app_bounds(root)
    width, height = right - left, bottom - top
    if width <= height:
        raise RuntimeError(f'expected the landscape game window, saw {width}×{height}')
    # RangeHud draws these two buttons on its canvas; use its logical viewport units.
    # The native HUD mirrors display-cutout insets so both thumbs keep the same space.
    cut = re.search(r'mDisplayCutout=DisplayCutout\{insets=Rect\((\d+), (\d+) - (\d+), (\d+)\)',
                    shell('dumpsys', 'window', 'displays'))
    l, t, r, b = map(int, cut.groups()) if cut else (0, 0, 0, 0)
    side, cap = max(l, r), max(t, b)
    unit = min((width - 2*side) / 620, (height - 2*cap) / 360)
    tap(right - side - 62 * unit, top + cap + 34 * unit)  # Steering
    time.sleep(.3)
    focused(RANGE)
    tap((right + left) / 2 - 90 * unit, (bottom + top) / 2 + 118 * unit)  # Exit to SteadyPlay
    focused(HOME)
    print('  In-game controls → Exit to SteadyPlay → HomeActivity', flush=True)

    open_from_home('Set up steering', PACKAGE + '.iqoolab.LabActivity')
    back_to_home(PACKAGE + '.iqoolab.LabActivity')
    open_from_home('More options', HOME)
    for label, activity in [('Steering lab', PACKAGE + '.iqoolab.LabActivity'),
                            ('Rover course', PACKAGE + '.MainActivity')]:
        open_from_home(label, activity)
        back_to_home(activity)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, help='dedicated emulator serial, e.g. emulator-5554')
    parser.add_argument('--apk', type=Path, help='APK to install with adb install -r (default: test installed app)')
    args = parser.parse_args()
    if not re.fullmatch(r'emulator-[0-9]+', args.serial):
        parser.error('--serial must be an explicit emulator-PORT serial')
    if args.apk and not args.apk.is_file():
        parser.error(f'APK not found: {args.apk}')
    try:
        check(args.serial, args.apk)
    except (RuntimeError, OSError, subprocess.TimeoutExpired, ET.ParseError) as exc:
        sys.exit(f'FAIL: {exc}')
    print('PASS: unified SteadyPlay navigation')
