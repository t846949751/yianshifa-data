#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
build_yianshifa.py — 打包「以案释法」安卓 APK (com.theo.yianshifa 1.2, versionCode 3)。

流程（沿用 ~/workspace/android-build 离线工具链，只读引用）：
  1. aapt2 compile + link -> 资源编译、R.java、assets/cases.json 打包
  2. javac (JDK17, -source/-target 8) -> class
  3. d8 -> classes.dex，打进 APK
  4. zipalign + apksigner（复用 android-build/app/build/debug.keystore）
  5. apksigner verify + aapt dump badging 核对

用法: python3 ~/workspace/yianshifa-apk/build_yianshifa.py
"""
import os
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
BUILD_DIR = os.path.join(HERE, "build")
PROJECT_DIR = os.path.join(HERE, "project")
ASSETS_SRC = os.path.join(PROJECT_DIR, "assets")
CASES_JSON = os.path.join(HERE, "cases.json")
OUT_APK = os.path.join(HERE, "以案释法.apk")

TOOLCHAIN = "/home/hatch/workspace/android-build"
JAVA_HOME = os.path.join(TOOLCHAIN, "jdk17")
BT = os.path.join(TOOLCHAIN, "sdk", "build-tools", "android-14")
AJ = os.path.join(TOOLCHAIN, "sdk", "platforms", "android-34", "android.jar")
KEYSTORE = os.path.join(TOOLCHAIN, "app", "build", "debug.keystore")

PACKAGE = "com.theo.yianshifa"
PKG_PATH = PACKAGE.replace(".", "/")


def run(cmd, **kw):
    print("+", " ".join(cmd))
    env = dict(os.environ)
    env["JAVA_HOME"] = JAVA_HOME
    env["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + env.get("PATH", "")
    subprocess.run(cmd, check=True, env=env, **kw)


def main():
    for p in (JAVA_HOME, BT, AJ, KEYSTORE, CASES_JSON):
        if not os.path.exists(p):
            sys.exit("缺少文件：%s" % p)

    # 把 cases.json 同步到 assets（不改 cases.json 本身）
    os.makedirs(ASSETS_SRC, exist_ok=True)
    dst_cases = os.path.join(ASSETS_SRC, "cases.json")
    if not (os.path.exists(dst_cases) and os.path.getsize(dst_cases) == os.path.getsize(CASES_JSON)):
        shutil.copyfile(CASES_JSON, dst_cases)

    if os.path.isdir(BUILD_DIR):
        shutil.rmtree(BUILD_DIR)
    classes = os.path.join(BUILD_DIR, "classes")
    dex = os.path.join(BUILD_DIR, "dex")
    gen = os.path.join(BUILD_DIR, "gen")
    for d in (classes, dex, gen):
        os.makedirs(d)

    res_zip = os.path.join(BUILD_DIR, "res.zip")
    apk_unsigned = os.path.join(BUILD_DIR, "app-unsigned.apk")
    apk_aligned = os.path.join(BUILD_DIR, "app-aligned.apk")

    # 1. 资源编译 + 链接（含 assets）
    run([os.path.join(BT, "aapt2"), "compile", "--dir",
         os.path.join(PROJECT_DIR, "res"), "-o", res_zip])
    run([os.path.join(BT, "aapt2"), "link", "-o", apk_unsigned,
         "-I", AJ, "--manifest", os.path.join(PROJECT_DIR, "AndroidManifest.xml"),
         "-A", ASSETS_SRC, "--java", gen, res_zip])

    # 2. javac
    java_files = [os.path.join(gen, *PKG_PATH.split("/"), "R.java")]
    src_root = os.path.join(PROJECT_DIR, "src")
    for dp_, _, fns in os.walk(src_root):
        for fn in sorted(fns):
            if fn.endswith(".java"):
                java_files.append(os.path.join(dp_, fn))
    run([os.path.join(JAVA_HOME, "bin", "javac"), "-encoding", "UTF-8",
         "-source", "8", "-target", "8", "-Xlint:none", "-cp", AJ, "-d", classes] + java_files)

    # 3. d8 -> classes.dex -> 打进 APK
    class_files = []
    for dp_, _, fns in os.walk(classes):
        for fn in sorted(fns):
            if fn.endswith(".class"):
                class_files.append(os.path.join(dp_, fn))
    run([os.path.join(BT, "d8"), "--lib", AJ, "--min-api", "26", "--output", dex] + class_files)
    run(["zip", "-q", apk_unsigned, "classes.dex"], cwd=dex)

    # 4. zipalign + 签名
    run([os.path.join(BT, "zipalign"), "-f", "4", apk_unsigned, apk_aligned])
    run([os.path.join(BT, "apksigner"), "sign",
         "--ks", KEYSTORE, "--ks-pass", "pass:android", "--key-pass", "pass:android",
         "--out", OUT_APK, apk_aligned])
    run([os.path.join(BT, "apksigner"), "verify", "--verbose", OUT_APK])

    print("\nAPK 已生成：", OUT_APK)
    print("大小：%.1f KB (%.2f MB)" % (os.path.getsize(OUT_APK) / 1024.0, os.path.getsize(OUT_APK) / 1024.0 / 1024.0))

    # 5. aapt dump badging 核对
    print("\n=== aapt dump badging ===")
    env = dict(os.environ)
    env["JAVA_HOME"] = JAVA_HOME
    env["PATH"] = os.path.join(JAVA_HOME, "bin") + os.pathsep + env.get("PATH", "")
    res = subprocess.run([os.path.join(BT, "aapt"), "dump", "badging", OUT_APK],
                         check=True, env=env, capture_output=True, text=True)
    for line in res.stdout.splitlines():
        if line.startswith(("package:", "sdkVersion:", "targetSdkVersion:",
                            "application-label:", "uses-permission:")):
            print(line)


if __name__ == "__main__":
    main()
