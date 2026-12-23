#!/usr/bin/env python3
"""Offline archive checks for synthetic test cases."""
import argparse
import collections
import hashlib
import io
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import unicodedata
import zipfile

APPS = ("calculator", "vault", "files", "finance")
LIB = "lib/arm64-v8a/libshield.so"
MAX = 32 * 1024 * 1024
BLOCKED = {"__pycache__", ".gradle", ".git", ".blood", "out", "build",
           "node_modules", ".idea", ".pytest_cache", ".venv", ".env", ".ssh",
           "local.properties", "key.properties", "mapping.txt", "credentials.json",
           "google-services.json", "id_rsa", "id_ed25519"}
SENSITIVE = re.compile(
    rb"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|"
    rb"(?:gh[pousr]_[A-Za-z0-9]{35,}|github_pat_[A-Za-z0-9_]{60,}|"
    rb"AKIA[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{35}|sk-proj-[A-Za-z0-9_-]{35,})|"
    rb"(?i:\b(?:storePassword|keyPassword|client_secret|api_key)\s*[:=]\s*[\"'][^'\"]{8,}[\"'])")

def require(ok, message):
    if not ok:
        raise ValueError(message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def read(path):
    require(path.is_file() and not path.is_symlink() and path.stat().st_size <= MAX,
            "invalid input file")
    return path.read_bytes()

def scan(data):
    require(not SENSITIVE.search(data), "possible credential material, details withheld")

def members(data):
    require(data.startswith(b"PK\x03\x04"), "ZIP header")
    result, seen, files = {}, set(), set()
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        require(len(z.filelist) <= 5000 and sum(i.file_size for i in z.filelist) <= MAX,
                "ZIP budget")
        scan(z.comment)
        for i in z.filelist:
            n = i.filename.rstrip("/")
            parts = unicodedata.normalize("NFKC", n).casefold().split("/")
            normalized = "/".join(parts)
            require(i.orig_filename == i.filename and normalized not in seen and
                    not any(s in {"", ".", ".."} or s.rstrip(". ") != s or s in BLOCKED
                            or s.startswith(".env.") for s in parts)
                    and not re.search(r"[\\:\x00-\x1f\x7f]", normalized), "unsafe ZIP path")
            seen.add(normalized)
            require(stat.S_IFMT(i.external_attr >> 16) in
                    {0, stat.S_IFDIR if i.is_dir() else stat.S_IFREG}
                    and not i.flag_bits & 1, "special or encrypted ZIP member")
            scan(i.comment)
            scan(i.extra)
            require(not normalized.endswith((".jks", ".keystore", ".pfx", ".p12", ".key",
                    ".pem", ".der", ".pyc", ".class", ".o", ".aab", ".idsig", ".jar",
                    ".tar", ".gz", ".7z", ".rar", ".bak", ".hprof")), "excluded file type")
            if i.is_dir():
                require(i.file_size == 0, "invalid directory")
                continue
            content = z.read(i)
            scan(content)
            files.add(normalized)
            result[n] = content
    for name in seen:
        parts = name.split("/")
        require(not any("/".join(parts[:j]) in files for j in range(1,len(parts))),
                "file and directory collision")
    return result

def source(data, receipts=None):
    tree = members(data)
    require(any(n.endswith("/shield/cli.py") or n == "shield/cli.py" for n in tree),
            "source missing Shield CLI")
    for n, b in tree.items():
        require(not n.lower().endswith((".so", ".zip", ".apk", ".dex")) and
                not b.startswith((b"PK\x03\x04", b"\x7fELF", b"dex\n")), "binary in source")
    for record in (receipts or {}).values():
        for path, digest in record.get("sources", {}).items():
            candidates = [v for k,v in tree.items() if ("/"+k).endswith("/shield/"+path)]
            require(len(candidates)==1 and sha(candidates[0])==digest, "archived source mismatch "+path)
    return len(tree)

def archive(data, expected, native, receipts):
    tree = members(data)
    if "SHA256SUMS" not in tree:
        return dict(source_files=source(data,receipts))
    sums = {}
    for line in tree["SHA256SUMS"].decode().splitlines():
        m = re.fullmatch(r"([a-f0-9]{64}) [ *](?:\./)?(.+)", line)
        require(m and m[2] not in sums, "invalid checksum list")
        sums[m[2]] = m[1]
    require(sums == {n:sha(b) for n,b in tree.items() if n!="SHA256SUMS"}, "bundle checksums")
    require({n:b for n,b in tree.items() if n.endswith(".apk")} == expected, "bundle APK mismatch")
    require(tree["libshield.so"] == native, "bundle library")
    for n,b in tree.items():
        if n not in expected and n not in {"source.zip","libshield.so"}:
            require(not n.lower().endswith((".apk",".zip",".so",".dex")) and
                    not b.startswith((b"PK\x03\x04", b"\x7fELF", b"dex\n")), "unexpected bundle binary")
    for app, record in receipts.items():
        require(json.loads(tree["evidence/"+app+".json"])==record, "bundle receipt mismatch")
    return dict(bundle_files=len(tree),source_files=source(tree["source.zip"],receipts))
