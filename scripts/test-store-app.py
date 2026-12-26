#!/usr/bin/env python3
"""Uses the store app like a person does, on a running emulator with the live online store:
opens it, updates an older copy of one of Moh's apps, removes it, and installs it again.

  python3 scripts/test-store-app.py <store.apk> <older-app.apk> [<older-device-agent.apk>]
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
    print('INSTALLED:', version())
    print(sh(f'dumpsys activity processes {APP}')[:3000])
    log = adb('logcat', '-d', check=False).splitlines()
    print('\n'.join([l for l in log if ' App/' in l or ' E AndroidRuntime' in l or 'ForegroundService' in l][-80:]))
    print('\n'.join(log[-60:]))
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


def window():
    """Android's own question, if one is on the screen: (text, x, y) of its yes button."""
    now = screen()
    if any(q in t for t, _, _ in now for q in ('Do you want to', 'ninstall this app', 'Install this app', 'Update this app')):
        for t, x, y in now:
            if t.lower() in ('ok', 'install', 'update'):
                return t, x, y


def confirm_until(done, what, seconds=240, questions=None):
    """Android asks once more in its own window; its button is pressed until the work is done.
    questions = how many windows are allowed (None: any number)."""
    end, seen = time.time() + seconds, 0
    while time.time() < end:
        if done():
            print('OK:', what, version(), '- questions:', seen)
            if questions is not None and seen != questions:
                fail(f'{what}: {seen} questions instead of {questions}')
            return
        w = window()
        if w:
            seen += 1
            print('system window:', w[0])
            sh(f'input tap {w[1]} {w[2]}')
        time.sleep(2)
    fail(what)


def asked():
    """How often Android wanted to ask since the start, from the store's own log (a closing window can linger on the screen)."""
    return adb('logcat', '-d', check=False).count('Android asks the user')


def without_question(done, what, seconds=240):
    end, before = time.time() + seconds, asked()
    while time.time() < end:
        finished = done()
        if asked() > before:
            fail(f'{what}: Android asked')
        if finished:
            print('OK:', what, version(), '- no question')
            return
        time.sleep(2)
    fail(what)


def older_from_store():
    """The older copy again, this time as if this store had installed it."""
    adb('uninstall', APP, check=False)
    adb('install', '-i', STORE, older)
    if version() != old:
        fail('older copy not installed')


def job():
    print(sh(f'cmd jobscheduler run -f {STORE} 71').strip())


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
# automatic updates wait for an unmetered network; some emulators call their Wi-Fi metered and prefer mobile data
sh('svc data disable')
print('networks:', sh('cmd netpolicy set metered-network AndroidWifi false; cmd netpolicy list wifi-networks').strip())
end = time.time() + 90
while 'PING github.com (' not in sh('ping -c 1 -W 2 github.com'):   # only the name lookup counts
    if time.time() > end:
        sys.exit('the emulator has no network')
    time.sleep(2)
adb('logcat', '-G', '16M', check=False)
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
if sdk >= 34:
    # the question comes before the download; after the yes the store is left, and the rest happens in the background
    end = time.time() + 60
    while not (w := window()):
        if time.time() > end:
            fail('no early question')
    if version():
        fail('installed before the question')
    sh(f'input tap {w[1]} {w[2]}')
    time.sleep(1)
    sh('input keyevent HOME')
    without_question(lambda: version() == new, 'installed in the background after one early question')
else:
    confirm_until(lambda: version() == new, 'installed')

if sdk >= 31:
    older_from_store()
    open_page()
    # opening the store may also start its background check, which can be faster than the press on "Update"
    end = time.time() + 60
    while version() == old and time.time() < end:
        hit = [(x, y) for t, x, y in screen() if t == 'Update']
        if hit:
            print('tap: Update')
            sh(f'input tap {hit[0][0]} {hit[0][1]}')
            break
        time.sleep(1)
    without_question(lambda: version() == new, 'updated silently')

    # Android allows the next silent update of the same app only half a minute after the last one
    time.sleep(45)
    older_from_store()
    sh('input keyevent HOME')
    if sdk >= 34:
        sh(f'monkey -p {APP} -c android.intent.category.LAUNCHER 1')
        time.sleep(4)
        job()
        time.sleep(45)
        if version() != old:
            fail('an app on the screen was replaced')
        print('OK: an app on the screen is left alone')
        sh('input keyevent HOME')
        sh(f'am kill {APP}')
        left = time.time()
        while version() == old and time.time() - left < 130:   # the check that found it in use may still be waiting
            time.sleep(5)
        if version() == old:
            job()
    else:
        job()
    without_question(lambda: version() == new, 'updated by the background job', 300)

if sdk >= 34 and len(sys.argv) > 3:
    # an app that works in the background with a foreground service (Device Agent) must not be cut off
    agent = 'com.mohdev.deviceagent'
    adb('install', '-g', '-i', STORE, sys.argv[3])
    sh(f'monkey -p {agent} -c android.intent.category.LAUNCHER 1')
    time.sleep(15)
    sh('input keyevent HOME')
    time.sleep(3)
    works = 'isForeground=true' in sh(f'dumpsys activity services {agent}')
    before = re.search(r'versionName=(\S+)', sh(f'dumpsys package {agent}')).group(1)
    print('Device Agent', before, 'foreground service:', works)
    if works:
        job()
        time.sleep(100)
        after = re.search(r'versionName=(\S+)', sh(f'dumpsys package {agent}')).group(1)
        if after != before:
            fail(f'Device Agent was replaced while its service ran: {after}')
        print('OK: a running foreground service is left alone')

crash = [l for l in adb('logcat', '-d', check=False).splitlines() if 'FATAL EXCEPTION' in l or f'ANR in {STORE}' in l]
if crash or not sh(f'pidof {STORE}').strip():
    fail(f'the store app stopped: {crash}')
print('PASSED')
