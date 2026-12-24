#!/usr/bin/env python3
"""Starts the minified release APK on a running emulator and uses it once: setup, scan, play, reopen.

R8 and resource shrinking can break code that only fails at run time (reflection, serializers, natives), which no
unit test sees because those run unshrunk. Usage: scripts/smoke_release.py <release.apk>. Needs adb on the PATH and an
English emulator without the app; on failure, build/smoke/ holds the log, the screen and its contents.
"""
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import wave
import xml.etree.ElementTree as ET

APP = "de.yurtemre.sonorakmp"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TONES = os.path.join(ROOT, "shared/src/androidHostTest/resources/tags")
OUT = os.path.join(ROOT, "build/smoke")
TITLE = "Smoke test"
# Slow machines (no KVM) can stretch every wait, e.g. SMOKE_PATIENCE=10.
PATIENCE = float(os.environ.get("SMOKE_PATIENCE", "1"))


def adb(*args, check=True):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace")
    if check and done.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)}: {done.stdout}{done.stderr}")
    return done.stdout


def shell(command, check=True):
    return adb("shell", command, check=check)


def crash():
    """The app's own crash, if there is one."""
    log = adb("logcat", "-d", "-b", "crash", check=False)
    return log if APP in log else None


def wait(what, probe, seconds=60):
    end = time.monotonic() + seconds * PATIENCE
    while True:
        if crash():
            raise RuntimeError(f"the app crashed while waiting for {what}")
        found = probe()
        if found:
            print(f"ok: {what}", flush=True)
            return found
        if time.monotonic() > end:
            raise TimeoutError(f"timed out waiting for {what}")
        time.sleep(1)


def nodes():
    # The dump fails while something on the screen moves; the caller just asks again.
    if "dumped to" not in shell("uiautomator dump /sdcard/smoke.xml 2>&1", check=False):
        return []
    try:
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/smoke.xml", check=False)).iter("node"))
    except ET.ParseError:
        return []


def find(label):
    """The centre of the enabled node whose text or description matches [label]."""
    pattern = re.compile(label, re.IGNORECASE)
    for node in nodes():
        if node.get("enabled") == "true" and any(pattern.fullmatch(node.get(a) or "") for a in ("text", "content-desc")):
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
            if right > left and bottom > top:
                return (left + right) // 2, (top + bottom) // 2
    return None


def tap(label, seconds=60):
    x, y = wait(f"'{label}'", lambda: find(label), seconds)
    shell(f"input tap {x} {y}")


def tap_through(label, arrived, seconds=60):
    """Taps [label] until [arrived] is on the screen: Android drops a tap that lands while a window is being replaced."""
    end = time.monotonic() + seconds * PATIENCE
    while True:
        tap(label, seconds)
        try:
            return wait(f"'{arrived}'", lambda: find(arrived), 10)
        except TimeoutError:
            if time.monotonic() > end:
                raise
            print(f"'{label}' had no effect, tapping it again", flush=True)


def write_song(path):
    """One minute of a quiet tone: long enough to still be playing when it is checked."""
    rate = 8000
    with wave.open(path, "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(rate)
        period = [1000 if i < 10 else -1000 for i in range(20)]
        out.writeframes(struct.pack("<20h", *period) * (rate * 60 // 20))


def copied(songs):
    try:
        shell("mkdir -p /sdcard/Music/Smoke")
        adb("push", *songs, "/sdcard/Music/Smoke/")
        return True
    except RuntimeError as error:
        print(str(error).strip(), flush=True)
        return False


def playing():
    """True once the app's media session plays; it says buffering or error while the decoder or the output fails."""
    session = shell("dumpsys media_session", check=False)
    return any(
        block.startswith(APP) and re.search(r"state=(PLAYING\(3\)|3),", block) for block in session.split("package=")[1:]
    )


def start():
    shell(f"am start -W -n {APP}/de.yurtemre.sonora.MainActivity")


def run(apk):
    adb("logcat", "-c", check=False)
    for scale in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        shell(f"settings put global {scale} 0")
    with tempfile.TemporaryDirectory() as tmp:
        song = os.path.join(tmp, f"{TITLE}.wav")
        write_song(song)
        # One tone per format, so every tag reader runs once.
        songs = [song] + [os.path.join(TONES, name) for name in sorted(os.listdir(TONES)) if name.startswith("tone.")]
        # Android reports a finished boot a little before the shared storage takes files.
        wait("the songs on the storage", lambda: copied(songs), 120)
    shell("content call --uri content://media --method scan_volume --arg external_primary")

    # Offline: the result must not hang on other servers, and the offer to update would cover the library.
    shell("cmd connectivity airplane-mode enable")
    shell("svc wifi disable; svc data disable")
    adb("install", "-r", "-g", apk)  # -g: the permission dialogs are Android's, not ours
    start()
    tap_through("Next", "A few permissions", 120)  # welcome
    tap_through("Next", "Choose folder")  # permissions
    tap("Choose folder")
    # Android's folder picker opens on the phone's storage: into Music, then allow it.
    tap("Music")
    tap("Use this folder")
    tap("Allow")
    tap("Get started")
    song_row = rf"{TITLE} by .*"
    wait("the library", lambda: find("Songs"), 120)
    tap("Songs")
    tap(song_row)
    wait("playback", playing)

    # What was saved (settings, library) must be readable by a new process.
    shell(f"am force-stop {APP}")
    start()
    wait("the library after a restart", lambda: find("Songs"), 120)
    tap("Songs")
    wait("the saved song", lambda: find(song_row))


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    try:
        run(sys.argv[1])
    except Exception as error:  # every failure ends with the evidence
        shutil.rmtree(OUT, ignore_errors=True)
        os.makedirs(OUT)
        with open(os.path.join(OUT, "logcat.txt"), "w") as log:
            log.write(adb("logcat", "-d", check=False))
        with open(os.path.join(OUT, "screen.png"), "wb") as png:
            png.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
        with open(os.path.join(OUT, "screen.xml"), "w") as xml:
            xml.write(adb("exec-out", "cat", "/sdcard/smoke.xml", check=False))
        shown = [node.get("text") or node.get("content-desc") for node in nodes()]
        print("On the screen:", " | ".join(text for text in shown if text), flush=True)
        about_app = [line for line in adb("logcat", "-d", check=False).splitlines() if APP in line and "NodeInfoDumper" not in line]
        print(*about_app[-40:], crash() or "", sep="\n", flush=True)
        sys.exit(f"::error::Release smoke test: {error}")
    print("The release build starts, scans, plays and reopens.")


if __name__ == "__main__":
    main()
