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
args = parser.parse_args()

if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:\.[0-9]+)?(?:b[0-9]*)?", args.tag):
    parser.error("Use a release tag such as v1.1.8, v1.3.0.1 or v1.4.1b.")

badging = subprocess.check_output(
    [args.aapt2, "dump", "badging", str(args.apk)], text=True
)
match = re.search(
    r"^package: name='(app\.onlyfi)' versionCode='([0-9]+)' versionName='([^']+)'",
    badging,
    re.MULTILINE,
)
version = args.version_name or args.tag[1:]
if not match or match[3] != version or not 3 <= int(match[2]) <= 2147483647:
    parser.error("The APK package, version name, and version code are invalid.")
if not args.check_only:
    expected_name = f"OnlyFy-{version}.apk"
    if args.apk.name != expected_name:
        parser.error(f"The signed APK filename must be {expected_name}.")
    with args.apk.open("rb") as stream:
        sha256 = hashlib.file_digest(stream, "sha256").hexdigest()
    feed_name = args.feed_name or ("update-mobile.json" if match[1].endswith(".mobile") else "update.json")
    print(json.dumps({
        "packageName": match[1],
        "versionCode": int(match[2]),
        "versionName": version,
        "apkUrl": f"https://github.com/gatofile/OnlyFy/releases/download/{args.tag}/{args.apk.name}",
        "sha256": sha256,
    }, indent=2))
