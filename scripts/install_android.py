"""Build and optionally install one multipath Android client. Python 3.9+."""
import argparse
import ipaddress
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from contextlib import ExitStack

ROOT = Path(__file__).resolve().parents[1]
MODES = {
    "redundancy": ("01-single-redundancy/Client", 11, 30, 24),
    "aggregation": ("02-single-aggregation/Client", 11, 30, 24),
    "mesh": ("03-d2d-mesh/Mesh/Client", 17, 34, 26),
}
PACKAGE = "com.neu.acceleration"
WINDOWS = os.name == "nt"


def output(*args):
    return subprocess.check_output(args, text=True).strip()


def java_home(version):
    candidates = [os.getenv(f"JAVA{version}_HOME"), os.getenv("JAVA_HOME")]
    if shutil.which("javac"):
        candidates.append(Path(shutil.which("javac")).resolve().parents[1])
    for home in filter(None, candidates):
        javac = Path(home) / "bin" / ("javac.exe" if WINDOWS else "javac")
        if javac.is_file() and re.match(rf"javac {version}\b", output(javac, "-version")):
            return str(Path(home).absolute())
    raise ValueError(f"Set JAVA{version}_HOME to a JDK {version} directory")


def ascii_path(path, stack):
    # Old Gradle workers on Windows may misread non-ASCII classpaths.
    if not WINDOWS or str(path).isascii():
        return path
    for letter in "ZYXWVUTSRQPONMLKJIHGFED":
        drive = letter + ":"
        if not Path(drive + "\\").exists():
            subprocess.run(["subst", drive, str(path)], check=True)
            stack.callback(subprocess.run, ["subst", drive, "/D"], check=True)
            return Path(drive + "\\")
    raise ValueError("Use ASCII paths for the checkout and GRADLE_USER_HOME")


def check_device(adb, serial, minimum, replace):
    if not re.fullmatch(r"[A-Za-z0-9_.:-]+", serial):
        raise ValueError("Invalid serial. Use adb devices -l")
    target = [adb, "-s", serial]
    if output(*target, "get-state") != "device":
        raise ValueError("Unlock the selected phone and authorize USB debugging")
    if int(output(*target, "shell", "getprop", "ro.build.version.sdk")) < minimum:
        raise ValueError(f"Android API {minimum}+ required")
    packages = output(*target, "shell", "pm", "list", "packages", PACKAGE)
    if f"package:{PACKAGE}" in packages.splitlines() and not replace:
        raise ValueError(f"{PACKAGE} already installed. All modes share this ID. Review before --replace")
    return target


def install(target, apk, replace):
    flags = []
    if replace:
        flags = ["-r"]
    elif re.search(r"(?m)^\s*-R[:\s]", output(*target, "shell", "pm", "help")):
        flags = ["-R"]
    subprocess.run([*target, "install", *flags, apk], check=True)
    if not output(*target, "shell", "pm", "path", PACKAGE).startswith("package:"):
        raise ValueError("Package verification failed")
    print("Installed", PACKAGE, "on selected device. Grant VPN permission on the phone.")


def build(args):
    folder, jdk, api, minimum = MODES[args.mode]
    host = ipaddress.IPv4Address(args.host)
    if host.is_multicast or host.is_loopback or host.is_reserved or host.is_unspecified or host.is_link_local:
        raise ValueError("Use the proxy's reachable IPv4 address")
    if args.device and any(host in ipaddress.ip_network(net) for net in
                           ("192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24")):
        raise ValueError("Replace the example IP before installing")
    sdk_dir = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if not sdk_dir or not Path(sdk_dir).is_dir():
        raise ValueError("Set ANDROID_HOME to the Android SDK directory")
    sdk = Path(sdk_dir).resolve()
    env = dict(os.environ, ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk), JAVA_HOME=java_home(jdk))
    if args.sdk:
        manager = sdk / "cmdline-tools/latest/bin" / ("sdkmanager.bat" if WINDOWS else "sdkmanager")
        sdk_env = dict(env, JAVA_HOME=java_home(17))
        subprocess.run([manager, "platform-tools", f"platforms;android-{api}", "build-tools;30.0.3"],
                       check=True, env=sdk_env)
    if not (sdk / f"platforms/android-{api}/android.jar").is_file() or not (sdk / "build-tools/30.0.3").is_dir():
        raise ValueError(f"Missing Android platform {api} or build-tools 30.0.3. Try --sdk")
    if args.device:
        adb = sdk / "platform-tools" / ("adb.exe" if WINDOWS else "adb")
        target = check_device(adb, args.device, minimum, args.replace)
    print(f"{args.mode}: JDK {jdk}, Android SDK {api}, min API {minimum}, UDP 18881/18882", flush=True)
    if args.check:
        return
    with ExitStack() as stack:
        client = ascii_path(ROOT, stack) / folder
        cache = Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")).absolute()
        cache.mkdir(parents=True, exist_ok=True)
        env["GRADLE_USER_HOME"] = str(ascii_path(cache, stack))
        command = [str(client / ("gradlew.bat" if WINDOWS else "gradlew")), "--no-daemon",
                   ":app:testDebugUnitTest", ":app:assembleDebug", f"-PproxyHost={host}",
                   "-PproxyWifiPort=18881", "-PproxyLtePort=18882"]
        if args.offline:
            command.append("--offline")
        subprocess.run(command, cwd=client, env=env, check=True)
    directory = ROOT / folder / "app/build/outputs/apk/debug"
    meta = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    name = meta["elements"][0]["outputFile"]
    if (meta["applicationId"] != PACKAGE or meta["variantName"] != "debug" or
            not re.fullmatch(r"[\w.-]+\.apk", name) or not (directory / name).is_file()):
        raise ValueError("Unexpected APK metadata or missing output")
    apk = directory / name
    print("APK:", apk, flush=True)
    if args.device:
        target = check_device(adb, args.device, minimum, args.replace)
        install(target, apk, args.replace)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=MODES)
    parser.add_argument("--host", required=True, help="proxy IPv4")
    parser.add_argument("--check", action="store_true", help="check prerequisites without building or installing")
    parser.add_argument("--sdk", action="store_true", help="install SDK packages with sdkmanager")
    parser.add_argument("--offline", action="store_true", help="use cached Gradle dependencies")
    parser.add_argument("--device", help="explicit adb serial to install on (default: build only)")
    parser.add_argument("--replace", action="store_true", help="allow replacing the existing client")
    args = parser.parse_args()
    if args.replace and not args.device:
        parser.error("--replace requires --device")
    if args.sdk and (args.check or args.offline):
        parser.error("--sdk cannot be used with --check or --offline")
    try:
        build(args)
    except (OSError, ValueError, subprocess.CalledProcessError, KeyError, IndexError) as exc:
        sys.exit(f"Error: {exc}")


if __name__ == "__main__":
    main()
