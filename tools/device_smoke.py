#!/usr/bin/env python3
"""设备冒烟测试：在模拟器/真机上跑一次真实转换（仅开发用）。

流程：安装 debug APK → 推入 MP3 → 用 VIEW intent 打开 → 点击“继续”→“开始转换”
→ 等待服务写完文件 → 校验 WAV 并把结果拉回本地。

用法：python3 tools/device_smoke.py [--serial emulator-5554] [--keep]
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
PKG = "com.pixeltune.app"
ACT = f"{PKG}/.MainActivity"
REMOTE_DIR = f"/data/data/{PKG}/files"


def adb(*args: str, timeout: int = 120, check: bool = True) -> str:
    r = subprocess.run([ADB, *args], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {r.stdout}{r.stderr}")
    return (r.stdout or "") + (r.stderr or "")


def wait_boot(timeout: int = 480) -> None:
    t0 = time.time()
    adb("wait-for-device")
    while time.time() - t0 < timeout:
        out = adb("shell", "getprop", "sys.boot_completed", check=False).strip()
        if out == "1":
            print(f"device booted in {time.time() - t0:.0f}s")
            return
        time.sleep(3)
    raise RuntimeError("device did not boot")


def ui_dump() -> ET.Element:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    start = xml.find("<?xml")
    if start > 0:
        xml = xml[start:]
    return ET.fromstring(xml)


def find_node(root: ET.Element, text: str) -> ET.Element | None:
    for node in root.iter("node"):
        for attr in ("text", "content-desc"):
            v = node.get(attr) or ""
            if text in v:
                return node
    return None


def tap_text(root: ET.Element, text: str, wait: float = 1.5) -> bool:
    node = find_node(root, text)
    if node is None:
        return False
    b = node.get("bounds", "")
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", b)
    if not m:
        return False
    x = (int(m.group(1)) + int(m.group(3))) // 2
    y = (int(m.group(2)) + int(m.group(4))) // 2
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(wait)
    return True


NOISE_DIALOGS = ("屡次停止运行", "isn't responding", "isn\'t responding", "无响应")


def wait_text(text: str, timeout: float = 20.0) -> ET.Element | None:
    t0 = time.time()
    while time.time() - t0 < timeout:
        root = ui_dump()
        if find_node(root, text) is not None:
            return root
        for noise in NOISE_DIALOGS:
            if find_node(root, noise) is not None:
                adb("shell", "input", "keyevent", "KEYCODE_BACK", check=False)
                time.sleep(1)
                break
        time.sleep(1.5)
    return None


def logcat_errors() -> str:
    out = adb("logcat", "-d", "-v", "brief", check=False)
    keep = []
    for line in out.splitlines():
        if "FATAL EXCEPTION" in line or "E AndroidRuntime" in line or (" E " in line and PKG in line):
            keep.append(line)
    return "\n".join(keep[-40:])


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default=None)
    ap.add_argument("--apk", default="dist/PixelTune-1.0-debug.apk")
    ap.add_argument("--audio", default="/tmp/pt/piano.mp3")
    ap.add_argument("--keep", action="store_true")
    args = ap.parse_args()

    if args.serial:
        global ADB_ARGS
        ADB_ARGS = ["-s", args.serial]
    wait_boot()
    # 统一竖屏，避免横屏下底部按钮不可见导致自动化失败
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0", check=False)
    adb("shell", "settings", "put", "system", "user_rotation", "0", check=False)
    # 部分 ROM 的 SystemUI 会弹 ANR 对话框，测试期间直接隐藏
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1", check=False)

    print("== install ==")
    print(adb("install", "-r", "-t", args.apk, timeout=300))
    # 预先授予通知权限，避免权限弹窗阻塞自动化
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS", check=False)
    adb("logcat", "-c", check=False)

    print("== push audio ==")
    adb("push", args.audio, "/data/local/tmp/smoke.mp3")
    adb("shell", "run-as", PKG, "mkdir", "-p", "files/inbox")
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/smoke.mp3", "files/inbox/smoke.mp3")

    # 用应用自己的 FileProvider（content://）而不是 file://：
    # file:// 会在系统回放 intent 时触发 FileUriExposedException（真机上能打崩 SystemUI）
    uri = f"content://{PKG}.fileprovider/inbox/smoke.mp3"
    print("== launch with VIEW ==", uri)
    adb("shell", "am", "start", "-W", "--grant-read-uri-permission",
        "-a", "android.intent.action.VIEW",
        "-d", uri, "-t", "audio/mpeg", "-n", ACT, timeout=120)

    if wait_text("导入音乐", 25) is None:
        print("import screen not reached")
        print(logcat_errors())
        return 1
    print("import screen OK")

    time.sleep(2)
    root = ui_dump()
    if not tap_text(root, "继续", 2):
        print("cannot find 继续 button; dump:")
        print(adb("shell", "cat", "/sdcard/ui.xml")[:2000])
        return 1

    if wait_text("转换配置", 20) is None:
        print("configure screen not reached"); print(logcat_errors()); return 1
    print("configure screen OK")

    root = ui_dump()
    if not tap_text(root, "开始转换", 2):
        print("cannot find 开始转换"); return 1
    print("conversion started")

    # 等待完成（progress → preview）；中途若出现权限弹窗则点允许
    t0 = time.time()
    ok = None
    while time.time() - t0 < 300:
        root = ui_dump()
        if find_node(root, "8-bit 试听") is not None:
            ok = root
            break
        for label in ("允许", "Allow", "Start now", "立即开始"):
            if tap_text(root, label, 1):
                break
        time.sleep(2)
    if ok is None:
        print("preview screen not reached in time"); print(logcat_errors()); return 1
    print("preview screen OK")

    time.sleep(3)
    out = adb("shell", "run-as", PKG, "ls", "-l", "files/exports", check=False)
    print("exports:\n" + out)
    m = re.search(r"pixeltune_(\d+)\.wav", out)
    if not m:
        print("no output file!"); print(logcat_errors()); return 1

    local = "/tmp/pt/device_output.wav"
    # 二进制用 exec-out（text 模式会破坏数据）
    with open(local, "wb") as f:
        r = subprocess.run([ADB, "exec-out",
                            f"run-as {PKG} cat files/exports/pixeltune_{m.group(1)}.wav"],
                           capture_output=True, timeout=300)
        f.write(r.stdout)
    print("pulled:", local, os.path.getsize(local), "bytes")
    head = open(local, "rb").read(12)
    assert head[:4] == b"RIFF" and head[8:12] == b"WAVE", "bad wav header"
    print("WAV header OK")

    errs = logcat_errors()
    if errs:
        print("== logcat (filtered) ==\n" + errs)
    print("SMOKE TEST PASSED", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
