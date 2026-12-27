#!/bin/sh
# Fetch pinned PRoot + libtalloc + libandroid-shmem (aarch64) from the official
# Termux package repository and place them in jniLibs as lib*.so so Android
# extracts them, executable, into nativeLibraryDir (W^X rule: binaries in
# writable app storage cannot be exec'd; APK native libs can).
#
# Provenance (verified 2026-12-27 against the repo Packages index):
#   proot            5.1.107.106  sha256 0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa
#   libtalloc        2.6.0        sha256 9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d
#   libandroid-shmem 0.7          sha256 0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6
# Licences: PRoot GPL-2.0, libtalloc LGPL-3.0-or-later, libandroid-shmem BSD-3-Clause.
# Source: https://github.com/termux/termux-packages (packages/proot etc.)
set -eu
BASE=https://packages.termux.dev/apt/termux-main
OUT="$(dirname "$0")/../app/src/main/jniLibs/arm64-v8a"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$OUT"

fetch() { # file sha256
  curl -fsSL -o "$TMP/$(basename "$1")" "$BASE/$1"
  echo "$2  $TMP/$(basename "$1")" | sha256sum -c -
  mkdir -p "$TMP/x-$(basename "$1" .deb)"
  (cd "$TMP/x-$(basename "$1" .deb)" && ar x "$TMP/$(basename "$1")" && tar -xf data.tar.xz)
}
fetch pool/main/p/proot/proot_5.1.107.106_aarch64.deb 0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa
fetch pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb 9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d
fetch pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb 0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6

P="$TMP/x-proot_5.1.107.106_aarch64/data/data/com.termux/files/usr"
cp "$P/bin/proot" "$OUT/libproot.so"
cp "$P/libexec/proot/loader" "$OUT/libprootloader.so"
cp "$TMP/x-libtalloc_2.6.0_aarch64/data/data/com.termux/files/usr/lib/libtalloc.so.2.6.0" "$OUT/libtalloc.so"
cp "$TMP/x-libandroid-shmem_0.7_aarch64/data/data/com.termux/files/usr/lib/libandroid-shmem.so" "$OUT/libandroid-shmem.so"

# libproot.so has DT_NEEDED "libtalloc.so.2", but Android only extracts APK
# native libs whose names match lib*.so, so the file must be libtalloc.so.
# Patch the DT_NEEDED string in place to the shorter name (NUL padded).
# This is the only modification; everything else is byte-identical to upstream.
python3 - "$OUT/libproot.so" <<'PY'
import sys
p = sys.argv[1]
data = open(p, 'rb').read()
old, new = b'libtalloc.so.2\x00', b'libtalloc.so\x00\x00\x00'
assert data.count(old) == 1, data.count(old)
open(p, 'wb').write(data.replace(old, new))
print('patched DT_NEEDED libtalloc.so.2 -> libtalloc.so')
PY
chmod 755 "$OUT"/*.so
sha256sum "$OUT"/*.so
echo "PRoot native libs ready in $OUT"
