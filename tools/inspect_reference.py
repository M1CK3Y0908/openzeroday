#!/usr/bin/env python3
"""Read-only structural inspection for the B01 ZeroDay reference artifacts.

Usage:
  python tools/inspect_reference.py hashes  ZeroDay.jar ZeroDay.json
  python tools/inspect_reference.py jar     reference/ZeroDay.jar
  python tools/inspect_reference.py version reference/ZeroDay.json
  python tools/inspect_reference.py descriptors reference/ZeroDay.jar
  python tools/inspect_reference.py identity reference/ZeroDay.jar

The script only reads ZIP metadata and JSON fields.  It never extracts,
decompiles or executes anything from the reference build.
"""

import argparse
import collections
import hashlib
import json
import re
import sys
import zipfile

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for block in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def cmd_hashes(args):
    for path in args.paths:
        print(f"{sha256(path)}  {path}")


def cmd_jar(args):
    path = args.path
    with zipfile.ZipFile(path) as zf:
        infos = zf.infolist()
        names = [i.filename for i in infos]
        print("path:", path)
        print("sha256:", sha256(path))
        print("entries:", len(infos), "unique names:", len(set(names)))
        print("compressed bytes:", sum(i.compress_size for i in infos))
        print("uncompressed bytes:", sum(i.file_size for i in infos))
        print("testzip:", zf.testzip())
        print("class count:", sum(1 for n in names if n.endswith(".class")))
        print("has net/minecraft/client/main/Main.class:",
              "net/minecraft/client/main/Main.class" in names)
        print("has net/minecraft/client/Minecraft.class:",
              "net/minecraft/client/Minecraft.class" in names)
        print("distinct timestamps:", sorted(set(i.date_time for i in infos)))
        print("--- MANIFEST ---")
        print(zf.read("META-INF/MANIFEST.MF").decode("utf-8", "replace"))
        print("--- META-INF (non-maven) ---")
        for n in names:
            if n.startswith("META-INF/") and not n.startswith("META-INF/maven/"):
                print(n)
        print("--- root entries ---")
        for n in names:
            if n.count("/") == 0 and not n.endswith("/"):
                print(n)
        print("--- roots: count bytes name ---")
        cnt, size = collections.Counter(), collections.Counter()
        for i in infos:
            root = i.filename.split("/")[0]
            cnt[root] += 1
            size[root] += i.file_size
        for root, n in cnt.most_common():
            print(f"{n:6d} {size[root]:12d} {root}")
        print("--- two-level packages: count name ---")
        two = collections.Counter("/".join(n.split("/")[:2])
                                  for n in names if "/" in n)
        for pkg, n in two.most_common(25):
            print(f"{n:6d} {pkg}")
        print("--- class file major versions ---")
        major = collections.Counter()
        for i in infos:
            if i.filename.endswith(".class"):
                with zf.open(i) as fh:
                    head = fh.read(8)
                major[int.from_bytes(head[6:8], "big")] += 1
        print(dict(sorted(major.items())))
        print("--- embedded module descriptors ---")
        for n in ("fabric.mod.json", "plugin.yml", "bungee.yml",
                  "velocity-plugin.json", "META-INF/sponge_plugins.json"):
            if n in names:
                print(n, zf.getinfo(n).file_size, "bytes")


def cmd_version(args):
    with open(args.path, encoding="utf-8-sig") as fh:
        j = json.load(fh)
    for key in ("id", "time", "releaseTime", "type", "mainClass",
                "minimumLauncherVersion", "assets", "inheritsFrom",
                "assetIndex", "javaVersion", "logging"):
        print(f"{key} = {json.dumps(j.get(key), ensure_ascii=False)}")
    libs = j.get("libraries", [])
    print("libraries:", len(libs))
    artifact = [l for l in libs if (l.get("downloads") or {}).get("artifact")]
    classifiers = [l for l in libs if (l.get("downloads") or {}).get("classifiers")]
    natives = [l for l in libs if l.get("natives")]
    print("with downloads.artifact:", len(artifact))
    print("with downloads.classifiers:", len(classifiers))
    print("with natives:", len(natives))
    urls = []
    for l in libs:
        d = l.get("downloads") or {}
        a = d.get("artifact") or {}
        if a.get("url"):
            urls.append(a["url"])
        for c in (d.get("classifiers") or {}).values():
            if c.get("url"):
                urls.append(c["url"])
    hosts = collections.Counter(re.match(r"https?://([^/]+)", u).group(1) for u in urls)
    print("library URL hosts:", dict(hosts))
    print("libraries without artifact:",
          [l.get("name") for l in libs
           if not ((l.get("downloads") or {}).get("artifact"))])
    for l in libs:
        d = l.get("downloads") or {}
        a = d.get("artifact") or {}
        print(f"{l.get('name')} | artifact_url={a.get('url', '')} | "
              f"artifact_sha1={a.get('sha1', '')} | artifact_size={a.get('size', '')}")
    print("minecraftArguments:", j.get("minecraftArguments"))


def cmd_identity(args):
    path = args.path
    with zipfile.ZipFile(path) as zf:
        names = zf.namelist()
        zd_assets = [n for n in names
                     if n.startswith("assets/minecraft/ZeroDay/")]
        print("assets/minecraft/ZeroDay entries:", len(zd_assets))
        for n in zd_assets[:80]:
            print(" asset:", n)
        if len(zd_assets) > 80:
            print(f" ... {len(zd_assets) - 80} more")
        print("--- text resources mentioning zeroday ---")
        for i in zf.infolist():
            if i.filename.endswith(("/", ".class", ".png", ".jpg", ".ogg",
                                    ".ttf", ".bin")) or i.file_size > 2_000_000:
                continue
            try:
                data = zf.read(i.filename)
            except Exception:
                continue
            count = len(re.findall(rb"(?i)zeroday", data))
            if count:
                print(f"{count:4d} {i.filename}")
        print("--- printable class strings for identity (selected classes) ---")
        for cn in ("zeroday/Sb8Z5eyi.class", "zeroday/wozrbir.class"):
            data = zf.read(cn)
            print(f"## {cn} ({len(data)} bytes)")
            for token in (rb"zeroday/", rb"store/intent/zerodevelop/",
                          rb"ZERODAYS", rb"GHOST", rb"MEME", rb"COMBAT",
                          rb"MOVEMENT", rb"RENDER", rb"PLAYER",
                          rb"addChatZeroDayMessage", rb"getBuildVersion"):
                print("  ", token.decode(), data.count(token))
        print("--- obfuscation indicators ---")
        for cn in ("Start.class", "Updater.class", "zeroday/Sb8Z5eyi.class"):
            data = zf.read(cn)
            print(cn, "MutableCallSite", data.count(b"MutableCallSite"),
                  "DES/CBC/PKCS5Padding", data.count(b"DES/CBC/PKCS5Padding"))
        print("--- URLs in class constant pools ---")
        urls = set()
        for n in names:
            if n.endswith(".class"):
                data = zf.read(n)
                for m in re.finditer(rb"https?://[\x21-\x7e]{4,}", data):
                    urls.add(m.group().decode("ascii", "replace")[:200])
        for u in sorted(urls):
            print(u)


def cmd_descriptors(args):
    with zipfile.ZipFile(args.path) as zf:
        names = zf.namelist()
        for n in ("fabric.mod.json", "plugin.yml", "bungee.yml",
                  "velocity-plugin.json", "META-INF/sponge_plugins.json"):
            if n in names:
                print("=" * 20, n)
                print(zf.read(n).decode("utf-8", "replace")[:2000])
        print("=" * 20, "LICENSE (first 12 lines)")
        lines = zf.read("LICENSE").decode("utf-8", "replace").splitlines()
        print("\n".join(lines[:12]))


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("hashes")
    p.add_argument("paths", nargs="+")
    p.set_defaults(func=cmd_hashes)
    p = sub.add_parser("jar")
    p.add_argument("path")
    p.set_defaults(func=cmd_jar)
    p = sub.add_parser("version")
    p.add_argument("path")
    p.set_defaults(func=cmd_version)
    p = sub.add_parser("descriptors")
    p.add_argument("path")
    p.set_defaults(func=cmd_descriptors)
    p = sub.add_parser("identity")
    p.add_argument("path")
    p.set_defaults(func=cmd_identity)
    args = ap.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
