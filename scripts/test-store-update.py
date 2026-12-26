#!/usr/bin/env python3
"""The store app updates itself, on a running emulator: build 1 finds build 2 on this machine.
Android 12+: silently after leaving the store. Older: notice, window, Android's own question. Then "What's new" is shown.

  python3 scripts/test-store-update.py <store-1.apk> <store-2.apk>
"""
import functools
import hashlib
import http.server
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time

STORE, PORT = 'com.mohdev.store', 8765


def adb(*args):
    r = subprocess.run(['adb', *args], capture_output=True, text=True, timeout=180)
    return r.stdout + r.stderr


def sh(cmd):
    return adb('shell', cmd)


def screen():
    sh('uiautomator dump /data/local/tmp/ui.xml')
    out = []
    for node in re.findall(r'<node [^>]*>', sh('cat /data/local/tmp/ui.xml')):
        text = re.search(r' text="([^"]*)"', node).group(1)
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', node).groups())
        if text:
            out.append((text, (x1 + x2) // 2, (y1 + y2) // 2))
    return out


def fail(what):
    print('ON SCREEN:', [t for t, _, _ in screen()])
    print(adb('logcat', '-d', '-t', '400')[-12000:])
    sys.exit(f'FAILED: {what}')


def build():
    m = re.search(r'versionCode=(\d+)', sh(f'dumpsys package {STORE}'))
    return int(m.group(1)) if m else None


def wait(what, test, seconds=90):
    end = time.time() + seconds
    while time.time() < end:
        hit = test()
        if hit:
            print('OK:', what)
            return hit
        time.sleep(1)
    fail(what)


def seen(*words, exact=True):
    for t, x, y in screen():
        if any(t.lower() == w.lower() if exact else w.lower() in t.lower() for w in words):
            return t, x, y


def tap(*words):
    _, x, y = wait(f'button {words}', lambda: seen(*words))
    sh(f'input tap {x} {y}')


def start():
    sh(f'am start -W -n {STORE}/.MainActivity')


old, new = sys.argv[1:3]
sdk = int(sh('getprop ro.build.version.sdk'))
www = tempfile.mkdtemp()
shutil.copy(new, os.path.join(www, 'store.apk'))
data = open(new, 'rb').read()
notes = '## 9.9.9\n- New: The test update arrived'
json.dump({'version': '9.9.9', 'build': 2, 'minBuild': 1, 'mandatory': False, 'notes': {'en': notes},
           'assets': {'android': {'url': f'http://10.0.2.2:{PORT}/store.apk', 'sha256': hashlib.sha256(data).hexdigest(), 'size': len(data)}}},
          open(os.path.join(www, 'latest.json'), 'w'))
server = http.server.ThreadingHTTPServer(('127.0.0.1', PORT), functools.partial(http.server.SimpleHTTPRequestHandler, directory=www))
threading.Thread(target=server.serve_forever, daemon=True).start()

adb('uninstall', STORE)
print(adb('install', old).strip())
if build() != 1:
    fail('build 1 installed')
if sdk >= 26:
    sh(f'appops set {STORE} REQUEST_INSTALL_PACKAGES allow')
else:
    sh('settings put secure install_non_market_apps 1')
if sdk >= 33:
    sh(f'pm grant {STORE} android.permission.POST_NOTIFICATIONS')
adb('logcat', '-c')
print('Android API', sdk)
start()
if sdk >= 31:
    wait('downloaded in the background', lambda: 'downloaded in the background' in adb('logcat', '-d'), 120)
    if build() != 1:
        fail('the store was replaced while it was open')
    sh('input keyevent KEYCODE_HOME')
    wait('installed without a question', lambda: build() == 2)
else:
    tap('Show')
    wait('window with the notes', lambda: seen('The test update arrived'))
    tap('Update')

    def confirmed():
        if build() == 2:
            return True
        hit = seen('Install') if seen('Do you want to install an update', exact=False) else None
        if hit:
            sh(f'input tap {hit[1]} {hit[2]}')
    wait('installed after Android asked', confirmed, 120)
sh('input keyevent KEYCODE_HOME')
time.sleep(3)
start()
tap("What's new")
wait('news after the update', lambda: seen('The test update arrived'))
crashes = adb('logcat', '-d', '-b', 'crash')
if 'FATAL EXCEPTION' in crashes:
    print('CRASHES (any app):', crashes[-6000:])   # Google's own apps on the emulator crash too
if f'Process: {STORE}' in crashes or f'ANR in {STORE}' in adb('logcat', '-d'):
    fail('the store crashed')
print('PASSED')
