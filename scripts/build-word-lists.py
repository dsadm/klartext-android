#!/usr/bin/env python3
"""Builds the bundled word lists in :core from their pinned sources.

Usage: python scripts/build-word-lists.py [folder with words and en_wordlist.combined.gz]
Without a folder the sources are downloaded. Their SHA-256 is checked either way.
"""
import base64
import gzip
import hashlib
import pathlib
import re
import sys
import urllib.request

GERMAN_URL = "https://raw.githubusercontent.com/enz/german-wordlist/1071d87d9535b57b80ec076c699f2578a28ee9dc/words"
GERMAN_SHA256 = "20095928ca70974fb5d86e44f10181cee16e2831b0d4b1a4ddd12c261aebc5e9"
# Version 54; googlesource serves files base64-encoded.
ENGLISH_URL = (
    "https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main"
    "/dictionaries/en_wordlist.combined.gz?format=TEXT"
)
ENGLISH_SHA256 = "07682388185c285d307e341d1733331af8699f735b4137e9f22571017fab69d2"
TARGET = pathlib.Path(__file__).parent.parent / "core/src/main/resources/de/dsadm/klartext/core/text"


def checked(name: str, data: bytes, sha256: str) -> bytes:
    actual = hashlib.sha256(data).hexdigest()
    if actual != sha256:
        sys.exit(f"{name}: SHA-256 {actual}, expected {sha256}")
    return data


def download(url: str) -> bytes:
    with urllib.request.urlopen(url) as response:
        return response.read()


def write(name: str, text: bytes) -> None:
    TARGET.mkdir(parents=True, exist_ok=True)
    # mtime=0 keeps the file identical from run to run.
    data = gzip.compress(text, 9, mtime=0)
    (TARGET / name).write_bytes(data)
    print(f"{name}: {text.count(10)} words, {len(data)} bytes")


if len(sys.argv) > 1:
    folder = pathlib.Path(sys.argv[1])
    german, english = (folder / "words").read_bytes(), (folder / "en_wordlist.combined.gz").read_bytes()
else:
    german, english = download(GERMAN_URL), base64.b64decode(download(ENGLISH_URL))

write("words-de.gz", checked("German", german, GERMAN_SHA256))
combined = gzip.decompress(checked("English", english, ENGLISH_SHA256)).decode("utf-8")
# Lowercase a-z only: that leaves out names such as "Claude".
words = re.findall(r"^ word=([a-z]+),", combined, re.MULTILINE)
write("words-en.gz", "".join(word + "\n" for word in words).encode())
