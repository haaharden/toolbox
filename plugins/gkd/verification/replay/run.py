"""Run only on a disposable pi_gkd_ AVD with both replay packages, never on real apps."""
import csv
import re
import subprocess
import sys
import time

serial, output, *subset = sys.argv[1:]

def adb(*args):
    return subprocess.check_output(['adb', '-s', serial, *map(str, args)], encoding='utf-8', errors='replace').strip()

if not serial.startswith('emulator-') or not adb('emu', 'avd', 'name').startswith('pi_gkd_'):
    raise SystemExit('Requires an isolated pi_gkd_ emulator')
K = 'com.kugou.android'
W = 'com.tencent.mm'
for package in [K, W]:
    dump = adb('shell', 'dumpsys', 'package', package)
    if 'versionCode=0 ' not in dump or 'targetSdk=35' not in dump:
        raise SystemExit('Install disposable replay packages first')
if 'com.self.zai.phone.ZaiAccessibilityService' not in adb('shell', 'settings', 'get', 'secure', 'enabled_accessibility_services'):
    raise SystemExit('Turn on the normal accessibility service first')

splash = K + '/.app.splash.SplashActivity'
media = K + '/.app.MediaActivity'
chat = W + '/.ui.LauncherUI'
mini = W + '/.plugin.appbrand.ui.AppBrandUI00'
other = W + '/.plugin.appbrand.ui.AppBrandUI4'
proxy = W + '/.plugin.appbrand.launching.AppBrandLaunchProxyUI'
# name, activity, sample, mode, wait in seconds, extra options
cases = [
    ('cold', splash, 12775410, 'normal', 3, '-S'),
    ('hot', splash, 13468987, 'normal', 3, '--activity-single-top'),
    ('gdt', splash, 13426030, 'normal', 3, '-S'),
    ('card', media, 15520336, 'normal', 3, ''),
    ('player', media, 18207953, 'normal', 3, '--activity-single-top'),
    ('close', media, 15024812, 'normal', 3, '--activity-single-top'),
    ('ambiguous', media, 16114590, 'normal', 2, '--activity-single-top'),
    ('late', splash, 13468987, 'silent', 7, '-S'),
    ('afterChat', chat, 15108441, 'normal', 8, '-S --es next .plugin.appbrand.ui.AppBrandUI00'),
    ('samePage', mini, 16958795, 'normal', 3, '--activity-single-top'),
    ('otherMini', other, 16920797, 'normal', 3, ''),
    ('reopen', mini, 16943989, 'normal', 3, '--activity-clear-top'),
    ('proxy', proxy, 15108441, 'normal', 3, ''),
    ('lateWeb', mini, 26677309, 'normal', 7, '--ei delay 4600'),
    ('feedback', mini, 13199282, 'normal', 2, ''),
    ('sticky', mini, 15108441, 'sticky', 4, ''),
    ('chat', chat, 'chat', 'guard聊天', 2, '-S'),
    ('capsule', mini, 'ordinary', 'guard普通弹窗', 2, ''),
    ('hidden', mini, 15108441, 'hidden', 2, ''),
    ('disabled', mini, 15108441, 'disabled', 2, ''),
    ('changed', mini, 15108441, 'replace', 2, ''),
    ('switch', mini, 15108441, 'switch', 2, ''),
] + [(word, mini, 15108441, 'guard'+word, 2, '') for word in
     ['登录', '授权', '确认支付', '权限说明', '同意', '观看完整视频领取奖励', '举报', '反馈']]

with open(output, 'w', encoding='utf-8-sig', newline='') as f:
    writer = csv.writer(f)
    writer.writerow(['case', 'snapshot', 'mode', 'removed', 'start_ms', 'visible_ms', 'actions', 'wrong', 'shown'])
    for name, page, sample, mode, wait, options in cases:
        if subset and name not in subset:
            continue
        tag = 'begin-' + str(time.monotonic_ns())
        adb('shell', 'log', '-p', 'i', '-t', 'SkipReplay', tag)
        result = adb('shell', 'am', 'start', '-W', *options.split(), '-n', page, '--es', 'sample', sample, '--es', 'mode', mode)
        if 'Error' in result:
            raise RuntimeError(result)
        time.sleep(wait)
        log = adb('logcat', '-d', '-b', 'main', '-v', 'raw', '-s', 'SkipReplay:I')
        if tag not in log:
            raise RuntimeError('Log marker not found for ' + name)
        log = log.rsplit(tag, 1)[-1]
        seen = re.search(r'removed=true ms=(\d+) visible=(\d+)', log)
        row = [name, sample, mode, int(bool(seen)), *(seen.groups() if seen else ['', '']),
               log.count('hits='), log.count('wrong='), int('shown ' in log)]
        print(row, flush=True)
        writer.writerow(row)
        f.flush()
        if 'shown ' not in log:
            raise RuntimeError('Fixture did not render ' + name)
