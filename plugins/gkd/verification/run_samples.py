"""Run after enabling one engine with the pinned subscription on a disposable AOSP emulator."""
import argparse
import csv
import subprocess
import time

parser = argparse.ArgumentParser()
parser.add_argument("adb")
parser.add_argument("serial")
parser.add_argument("engine", choices=["GKD", "Toolbox"])
parser.add_argument("csv")
parser.add_argument("--rounds", type=int, default=2)
args = parser.parse_args()

def adb(*words):
    return subprocess.check_output([args.adb, "-s", args.serial, *words], encoding="utf-8", errors="replace").strip()

if not args.serial.startswith("emulator-") or not adb("emu", "avd", "name").startswith("pi_gkd_"):
    raise SystemExit("Use a dedicated pi_gkd_ AVD containing the sample APK")
if "GKD sample" not in adb("shell", "dumpsys", "package", "com.kugou.android"):
    # Check the fixture's unique exported class before sending any lifecycle commands.
    component = adb("shell", "cmd", "package", "resolve-activity", "--brief", "-n", "com.kugou.android/.app.SensitiveActivity")
    if "SensitiveActivity" not in component:
        raise SystemExit("Fixture missing")
expected = "li.songe.gkd/" if args.engine == "GKD" else "com.self.zai/"
services = adb("shell", "settings", "get", "secure", "enabled_accessibility_services")
if not services.startswith(expected) or ":" in services:
    raise SystemExit("Enable only the engine being tested")

with open(args.csv, "w", encoding="utf-8", newline="") as file:
    writer = csv.writer(file)
    writer.writerow(["engine", "round", "sample", "app_observed_removed", "latency_ms", "wrong_actions", "observation_ms", "fixture_log"])
    for repeat in range(1, args.rounds + 1):
        for scenario, window in [("splash", 7500), ("icon", 7500), ("silent", 10500), ("priority", 7500),
                                 ("expiry", 8000), ("switch", 7700), ("login", 3500), ("payment", 3500),
                                 ("permission", 3500), ("sticky", 3500)]:
            sensitive = scenario in ("login", "payment", "permission")
            activity = "SensitiveActivity" if sensitive else "MediaActivity"
            adb("shell", "input", "keyevent", "3")
            adb("shell", "am", "force-stop", "com.kugou.android")
            adb("logcat", "-c")
            adb("shell", "am", "start", "-W", "-n", "com.kugou.android/.app." + activity,
                "--es", "sample", scenario, "--ei", "observe", str(window))
            time.sleep(window / 1000 + .5)
            messages = adb("logcat", "-d", "-v", "raw", "GkdSample:I", "*:S").splitlines()
            observed = [msg for msg in messages if " observed " in msg]
            action = [msg for msg in messages if " wrong=" in msg]
            removed = "unobserved" if not observed else str(any("removed=true" in msg for msg in observed)).lower()
            latency = next((msg.split("latencyMs=")[-1] for msg in action if "removed=true" in msg), "")
            row = [args.engine, repeat, scenario, removed, latency, sum("wrong=true" in msg for msg in action), window]
            writer.writerow(row + [" | ".join(messages)])
            print(*row, flush=True)
            file.flush()
