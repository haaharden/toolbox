"""Build the isolated sample APK with Android SDK 36 build tools and an ephemeral key."""
import argparse
from pathlib import Path
import os
import subprocess
import zipfile

parser = argparse.ArgumentParser()
parser.add_argument("sdk", type=Path)
parser.add_argument("output", type=Path)
args = parser.parse_args()
base = Path(__file__).resolve().parent
out = args.output.resolve()
out.mkdir(parents=True, exist_ok=True)
tools = args.sdk / "build-tools" / "36.0.0"
android = args.sdk / "platforms" / "android-36" / "android.jar"
classes = out / "classes"
classes.mkdir(exist_ok=True)

def run(*command):
    subprocess.run(list(map(str, command)), check=True)

run("javac", "--release", "8", "-encoding", "UTF-8", "-classpath", android, "-d", classes, *base.glob("*.java"))
suffix = ".bat" if os.name == "nt" else ""
run(tools / ("d8" + suffix), "--lib", android, "--min-api", "28", "--output", out, *classes.rglob("*.class"))
raw = out / "raw.apk"
run(tools / "aapt", "package", "-f", "-M", base / "AndroidManifest.xml", "-I", android, "-F", raw)
with zipfile.ZipFile(raw, "a") as apk:
    apk.write(out / "classes.dex", "classes.dex")
aligned = out / "aligned.apk"
run(tools / "zipalign", "-f", "4", raw, aligned)
key = out / "fixture.jks"
if not key.exists():
    run("keytool", "-genkeypair", "-keyalg", "RSA", "-alias", "fixture", "-keystore", key, "-storepass", "fixture", "-keypass", "fixture", "-dname", "CN=Isolated fixture")
run(tools / ("apksigner" + suffix), "sign", "--ks", key, "--ks-pass", "pass:fixture", "--out", out / "fixture.apk", aligned)
