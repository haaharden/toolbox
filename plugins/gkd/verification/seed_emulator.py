"""Seed the two engines on a dedicated, rootable AOSP AVD. Both apps must have launched once."""
import argparse
import json
from pathlib import Path
import shlex
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument("adb")
parser.add_argument("serial")
parser.add_argument("engine", choices=["GKD", "Toolbox"])
args = parser.parse_args()

def adb(*words):
    return subprocess.check_output([args.adb, "-s", args.serial, *words], encoding="utf-8").strip()

def shell(command):
    return adb("shell", command)

if not args.serial.startswith("emulator-") or not adb("emu", "avd", "name").startswith("pi_gkd_"):
    raise SystemExit("Requires a dedicated pi_gkd_ AOSP AVD")
if shell("id -u") != "0":
    raise SystemExit("Run adb root on the dedicated AVD")
fixture_activity = "com.kugou.android/.app.SensitiveActivity"
if fixture_activity not in shell("cmd package resolve-activity --brief -n " + fixture_activity):
    raise SystemExit("Install the fixture first")

source = Path(__file__).with_name("subscription.json")
sub = json.loads(source.read_text(encoding="utf-8"))
package = "li.songe.gkd" if args.engine == "GKD" else "com.self.zai"
service = ("com.google.android.accessibility.selecttospeak.SelectToSpeakService" if args.engine == "GKD"
           else "com.self.zai.phone.ZaiAccessibilityService")
base = "/data/user/0/" + package
uid = shell("stat -c %u " + base)
shell("am force-stop " + package)

def install_file(path, destination):
    adb("push", str(path), "/data/local/tmp/gkd-compat.json")
    shell(f"cp /data/local/tmp/gkd-compat.json {destination} && chown {uid}:{uid} {destination} && restorecon {destination}")

if args.engine == "GKD":
    install_file(source, base + "/files/subscription/86.json")
    db = base + "/files/db/gkd.db"
    sql = ("BEGIN; UPDATE subs_item SET enable=0; INSERT OR REPLACE INTO subs_item "
           "(id,ctime,mtime,enable,enable_update,`order`) VALUES(86,1,1,1,0,1); "
           "INSERT OR REPLACE INTO subs_category_config (enable,subs_id,category_key) VALUES(1,86,6); COMMIT;")
    shell("sqlite3 " + db + " " + shlex.quote(sql))
    shell("monkey -p li.songe.gkd 1")
else:
    store = base + "/files/gkd-data"
    shell(f"mkdir -p {store}/subs && chown {uid}:{uid} {store} {store}/subs && restorecon -R {store}")
    install_file(source, store + "/subs/sub_86.json")
    with tempfile.TemporaryDirectory() as directory:
        for name, data in [("settings", {"enabled":True,"autoUpdateSubscriptions":False,"groupOverrides":{"c:86:6":True}}),
                           ("subscriptions_meta", [{"id":-2,"name":"内置通用开屏跳过","enabled":False},
                             {"id":86,"name":sub["name"],"version":89,"enabled":True,"timingFieldsCached":True}])]:
            local = Path(directory) / (name + ".json")
            local.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
            install_file(local, store + "/" + local.name)
    shell("am start -n com.self.zai/com.self.toolbox.ToolboxActivity --es toolbox_plugin gkd")
shell("settings put secure enabled_accessibility_services " + package + "/" + service)
shell("settings put secure accessibility_enabled 1")
