#!/usr/bin/env python3
"""Check an OnlyFy release APK and produce its update feed entry."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("tag")
parser.add_argument("apk", type=Path)
parser.add_argument("--aapt2", default="aapt2")
parser.add_argument("--check-only", action="store_true")
parser.add_argument("--version-name", default=None)
parser.add_argument("--feed-name", default=None)
parser.add_argument("--arm64", type=Path, default=None, help="the smaller ARM64 edition")
parser.add_argument("--notes", type=Path, default=None, help="text file with what this version adds")
args = parser.parse_args()

if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:\.[0-9]+)?(?:b[0-9]*)?", args.tag):
    parser.error("Use a release tag such as v1.1.8, v1.3.0.1 or v1.4.1b.")


def package(apk):
    badging = subprocess.check_output([args.aapt2, "dump", "badging", str(apk)], text=True)
    return badging, re.search(
        r"^package: name='(app\.onlyfi)' versionCode='([0-9]+)' versionName='([^']+)'",
        badging,
        re.MULTILINE,
    )


def digest(apk):
    with apk.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


badging, match = package(args.apk)
version = args.version_name or args.tag[1:]
if not match or match[3] != version or not 3 <= int(match[2]) <= 2147483647:
    parser.error("The APK package, version name, and version code are invalid.")
if not args.check_only:
    expected_name = f"OnlyFy-{version}.apk"
    if args.apk.name != expected_name:
        parser.error(f"The signed APK filename must be {expected_name}.")
    download = f"https://github.com/gatofile/OnlyFy/releases/download/{args.tag}/"
    feed = {
        "packageName": match[1],
        "versionCode": int(match[2]),
        "versionName": version,
        "apkUrl": download + args.apk.name,
        "sha256": digest(args.apk),
    }
    # Versions before 1.5.49.40b ignore the fields below and use the file above.
    if args.arm64:
        if args.arm64.name != f"OnlyFy-{version}-arm64.apk":
            parser.error(f"The ARM64 APK filename must be OnlyFy-{version}-arm64.apk.")
        small_badging, small = package(args.arm64)
        if not small or small.groups() != match.groups():
            parser.error("The ARM64 APK is not the same version.")
        if not re.search(r"^native-code: 'arm64-v8a'$", small_badging, re.MULTILINE):
            parser.error("The ARM64 APK must contain ARM64 code only.")
        feed["arm64ApkUrl"] = download + args.arm64.name
        feed["arm64Sha256"] = digest(args.arm64)
    if args.notes:
        feed["notes"] = args.notes.read_text(encoding="utf-8").strip()
        if not 0 < len(feed["notes"]) <= 1500:
            parser.error("The notes must have 1 to 1500 characters.")
    print(json.dumps(feed, indent=2))
