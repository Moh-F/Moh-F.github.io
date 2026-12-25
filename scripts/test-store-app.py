#!/usr/bin/env python3
"""Uses the store app like a person does, on a running emulator with the live online store:
opens it, updates an older copy of one of Moh's apps, removes it, and installs it again.

  python3 scripts/test-store-app.py <store.apk> <older-app.apk>
"""
import re
import subprocess
import sys
import time

STORE, APP, SLUG = 'com.mohdev.store', 'com.mohdev.alathan', 'mawaqit-alathan'


def adb(*args, check=True):
    r = subprocess.run(['adb', *args], capture_output=True, text=True, timeout=180)
    if check and r.returncode:
        sys.exit(f'adb {args}: {r.stdout}{r.stderr}')
    return r.stdout + r.stderr


def sh(cmd):
    return adb('shell', cmd, check=False)


def screen():
    sh('uiautomator dump /data/local/tmp/ui.xml')
    xml = sh('cat /data/local/tmp/ui.xml')
    out = []
    for node in re.findall(r'<node [^>]*>', xml):
        text = re.search(r' text="([^"]*)"', node).group(1)
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', node).groups())
        if text:
            out.append((text, (x1 + x2) // 2, (y1 + y2) // 2))
    return out


def fail(what):
    print('ON SCREEN:', [t for t, _, _ in screen()])
    print(adb('logcat', '-d', '-t', '400', check=False)[-12000:])
    sys.exit(f'FAILED: {what}')


def wait_text(*words, seconds=90):
    end = time.time() + seconds
    while time.time() < end:
        for t, x, y in screen():
            if t.lower() in [w.lower() for w in words]:
                return t, x, y
        time.sleep(1)
    fail(f'none of {words} appeared')


def tap(*words, seconds=90):
    t, x, y = wait_text(*words, seconds=seconds)
    print('tap:', t)
    sh(f'input tap {x} {y}')
    time.sleep(2)


def version():
    m = re.search(r'versionName=(\S+)', sh(f'dumpsys package {APP}'))
    return m.group(1) if m else None


def confirm_until(done, what, seconds=240):
    """Android asks once more in its own window; its button is pressed until the work is done."""
    end = time.time() + seconds
    while time.time() < end:
        if done():
            print('OK:', what, version())
            return
        for t, x, y in screen():
            if t.lower() in ('ok', 'install', 'update') and any(q in s for s, _, _ in screen() for q in ('Do you want to', 'Uninstall this app', 'uninstall this app')):
                print('system window:', t)
                sh(f'input tap {x} {y}')
                break
        time.sleep(2)
    fail(what)


def open_page():
    print(sh(f'am start -W -a android.intent.action.VIEW -d mohstore://app/{SLUG} {STORE}').strip().splitlines()[-1:])
    time.sleep(3)


sdk = int(sh('getprop ro.build.version.sdk'))
store, older = sys.argv[1:3]
adb('install', '-r', store)
adb('install', '-r', older)
if sdk >= 26:
    sh(f'appops set {STORE} REQUEST_INSTALL_PACKAGES allow')
else:
    sh('settings put secure install_non_market_apps 1')
if sdk >= 33:
    sh(f'pm grant {STORE} android.permission.POST_NOTIFICATIONS')
sh('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0')
adb('logcat', '-c', check=False)

old = version()
print('Android API', sdk, '- older copy:', old)
open_page()
wait_text('Update')
tap('Update')
confirm_until(lambda: version() not in (None, old), 'updated')
new = version()

open_page()
tap('Uninstall')
confirm_until(lambda: version() is None, 'removed')

open_page()
tap('Install')
confirm_until(lambda: version() == new, 'installed')

crash = [l for l in adb('logcat', '-d', check=False).splitlines() if 'FATAL EXCEPTION' in l or f'ANR in {STORE}' in l]
if crash or not sh(f'pidof {STORE}').strip():
    fail(f'the store app stopped: {crash}')
print('PASSED')
