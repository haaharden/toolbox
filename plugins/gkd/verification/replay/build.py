"""Build two disposable test apps from public snapshot ZIPs. Never extract images or page text."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile

base = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument('sdk', type=Path)
parser.add_argument('output', type=Path)
args = parser.parse_args()

# Snapshot -> retained subtree and normal dismiss target. None means no safe target.
KUGOU = {12775410: (3, 6), 13426030: (3, 9), 13468987: (3, 8), 15520336: (135, 145),
         18207953: (117, 120), 15024812: (233, 236), 16114590: (390, None)}
WECHAT = {15108441: (56, 63), 16943989: (159, 225), 16920797: (166, 218),
          26677309: (17, 20), 13199282: (28, None), 16958795: (67, 74)}
labels = {'广告', '跳过', '3跳过', '关闭广告', '关闭', '查看详情', 'SplashCard', 'SplashDrawer',
          'SplashShakingView', 'GdtAdFrame', 'GdtCountDownView', 'createSkipView'}

def snapshot(number, root, target):
    with zipfile.ZipFile(args.output / f'{number}.zip') as z:
        data = json.loads(z.read(next(n for n in z.namelist() if n.endswith('.json'))))
    yield f'case "{number}": scale({data["screenWidth"]},{data["screenHeight"]});'
    keep = set()
    for n in sorted(data['nodes'], key=lambda v: v['id']):
        i, parent, a = n['id'], n['pid'], n['attr']
        if i != root and parent not in keep:
            continue
        keep.add(i)
        def string(value):
            return json.dumps(value if value in labels else None, ensure_ascii=False)
        values = [i, parent, *(a[k] for k in ['left', 'top', 'width', 'height']),
                  json.dumps(a['name']), string(a.get('text')), string(a.get('desc')),
                  json.dumps(a['clickable']), json.dumps(i == target)]
        yield ' add(' + ','.join(map(str, values)) + ');'
    yield ' break;'

for package, activities, snapshots in [
    ('com.kugou.android', ['app.splash.SplashActivity', 'app.MediaActivity'], KUGOU),
    ('com.tencent.mm', ['ui.LauncherUI', 'plugin.appbrand.ui.AppBrandUI00', 'plugin.appbrand.ui.AppBrandUI4',
                        'plugin.appbrand.launching.AppBrandLaunchProxyUI'], WECHAT),
]:
    out = args.output / package
    out.mkdir(parents=True, exist_ok=True)
    manifest = (f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}">'
                '<uses-sdk android:minSdkVersion="29" android:targetSdkVersion="35"/>'
                '<application android:label="Replay" android:theme="@android:style/Theme.Material.Light.NoActionBar">')
    for activity in activities:
        name = package + '.' + activity
        manifest += f'<activity android:exported="true" android:name="{name}"/>'
        pkg, cls = name.rsplit('.', 1)
        (out / (cls + '.java')).write_text(f'package {pkg}; public class {cls} extends replay.Page {{}}')
    (out / 'AndroidManifest.xml').write_text(manifest + '</application></manifest>')
    cases = '\n'.join(line for key, pair in snapshots.items() for line in snapshot(key, *pair))
    (out / 'Page.java').write_text((base / 'Page.java').read_text(encoding='utf-8').replace('// SNAPSHOTS', cases), encoding='utf-8')
    shutil.copyfile(base.parent / 'fixture' / 'build.py', out / 'build.py')
    subprocess.run([sys.executable, out / 'build.py', args.sdk, out], check=True)
