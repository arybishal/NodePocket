#!/usr/bin/env python3
"""NodePocket manual build: aapt2 + kotlinc + d8 + zipalign + apksigner.

No Gradle/AndroidX dependencies: plain Kotlin Views against android.jar.
Signing key lives OUTSIDE the repo in ~/workspace/nodepocket-keys/.
Passwords are passed to apksigner via environment variables, never argv/logs.
"""
import glob
import os
import shutil
import subprocess
import sys
import zipfile

HOME = os.path.expanduser("~")
PROJ = f"{HOME}/workspace/nodepocket"
SDK = f"{HOME}/workspace/tools/android-sdk"
BT = f"{SDK}/build-tools/35.0.0"
JAVA_HOME = f"{HOME}/workspace/tools/jdk-17.0.21.1+2"
KOTLINC = f"{HOME}/workspace/tools/kotlinc/bin/kotlinc"
STDLIB = f"{HOME}/workspace/tools/kotlinc/lib/kotlin-stdlib.jar"
VERSION_CODE = "5"
VERSION_NAME = "0.3.2"
OUT = f"{HOME}/workspace/NodePocket-v{VERSION_NAME}.apk"

env = dict(os.environ, JAVA_HOME=JAVA_HOME, PATH=JAVA_HOME + "/bin:" + os.environ["PATH"])


def run(cmd, extra_env=None):
    print("+", " ".join(cmd[:6]), "..." if len(cmd) > 6 else "")
    e = dict(env)
    if extra_env:
        e.update(extra_env)
    r = subprocess.run(cmd, env=e, capture_output=True, text=True)
    if r.returncode != 0:
        print(r.stdout[-6000:])
        print(r.stderr[-6000:])
        raise SystemExit("FAILED: " + cmd[0])
    return r


B = f"{PROJ}/build/app"
if os.path.exists(B):
    shutil.rmtree(B)
os.makedirs(B + "/classes")
os.makedirs(B + "/gen")

run([BT + "/aapt2", "compile", "--dir", PROJ + "/app/src/main/res", "-o", B + "/res.zip"])
run([BT + "/aapt2", "link", "-o", B + "/linked.apk",
     "-I", SDK + "/platforms/android-35/android.jar",
     "--manifest", PROJ + "/app/src/main/AndroidManifest.xml",
     "--java", B + "/gen",
     "--min-sdk-version", "28", "--target-sdk-version", "35",
     "--version-code", VERSION_CODE, "--version-name", VERSION_NAME,
     B + "/res.zip"])
run([JAVA_HOME + "/bin/javac", "-classpath", SDK + "/platforms/android-35/android.jar",
     "-d", B + "/classes", B + "/gen/com/bishalaryal/nodepocket/R.java"])

kt = sorted(glob.glob(PROJ + "/app/src/main/kotlin/**/*.kt", recursive=True))
print("Kotlin files:", [os.path.basename(k) for k in kt])
run([KOTLINC, "-classpath",
     SDK + "/platforms/android-35/android.jar:" + B + "/classes:" + STDLIB,
     "-d", B + "/classes", "-jvm-target", "17"] + kt)

classes = glob.glob(B + "/classes/**/*.class", recursive=True)
run([BT + "/d8", "--release", "--min-api", "28",
     "--lib", SDK + "/platforms/android-35/android.jar",
     "--output", B] + classes + [STDLIB])

libs = sorted(glob.glob(PROJ + "/app/src/main/jniLibs/arm64-v8a/*.so"))
assert libs, "PRoot native libs missing; run scripts/fetch-proot.sh"
with zipfile.ZipFile(B + "/linked.apk") as zin, \
        zipfile.ZipFile(B + "/unsigned.apk", "w") as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        ct = zipfile.ZIP_STORED if item.filename == "resources.arsc" else zipfile.ZIP_DEFLATED
        zout.writestr(zipfile.ZipInfo(item.filename), data, compress_type=ct)
    zout.write(B + "/classes.dex", "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
    for lib in libs:
        # Stored (not deflated) so zipalign -p page-aligns them for extraction.
        zout.write(lib, "lib/arm64-v8a/" + os.path.basename(lib),
                   compress_type=zipfile.ZIP_STORED)
print("Packaged native libs:", [os.path.basename(l) for l in libs])

run([BT + "/zipalign", "-f", "-p", "4", B + "/unsigned.apk", B + "/aligned.apk"])

props = {}
with open(f"{HOME}/workspace/nodepocket-keys/key.properties") as fh:
    for line in fh:
        if "=" in line:
            k, v = line.strip().split("=", 1)
            props[k] = v
run([BT + "/apksigner", "sign",
     "--ks", f"{HOME}/workspace/nodepocket-keys/nodepocket-release.jks",
     "--ks-key-alias", props["keyAlias"],
     "--ks-pass", "env:NP_STORE_PASS", "--key-pass", "env:NP_KEY_PASS",
     "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
     "--out", OUT, B + "/aligned.apk"],
    extra_env={"NP_STORE_PASS": props["storePassword"],
               "NP_KEY_PASS": props["keyPassword"]})

print(run([BT + "/apksigner", "verify", "--verbose", "--print-certs", OUT]).stdout)
run([BT + "/zipalign", "-c", "-p", "4", OUT])
print(run([BT + "/aapt", "dump", "badging", OUT]).stdout)
print(run([BT + "/aapt", "dump", "permissions", OUT]).stdout)
print("APK:", OUT, os.path.getsize(OUT), "bytes")
