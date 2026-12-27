# Third-party notices

NodePocket itself is GPL-3.0-or-later (see LICENSE). The components below
keep their own licences. Nothing here is a mystery binary: every bundled
file has a pinned source, version and SHA-256, and
`scripts/fetch-proot.sh` reproduces the bundled native libraries.

## Bundled in the APK (arm64-v8a, as `lib*.so` in jniLibs)

Fetched 2026-12-27 from the official Termux package repository
(https://packages.termux.dev/apt/termux-main), hashes verified against the
repository Packages index. Source recipes:
https://github.com/termux/termux-packages

| Component | Version | Licence | Package (.deb) SHA-256 |
|---|---|---|---|
| PRoot (`libproot.so`, `libprootloader.so`) | 5.1.107.106 | GPL-2.0 | `0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa` |
| libtalloc (`libtalloc.so`) | 2.6.0 | LGPL-3.0-or-later | `9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d` |
| libandroid-shmem (`libandroid-shmem.so`) | 0.7 | BSD-3-Clause | `0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6` |

Package paths in the repository:

- `pool/main/p/proot/proot_5.1.107.106_aarch64.deb`
- `pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb`
- `pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb`

Extracted file SHA-256 (before the one documented patch below):

- `proot` binary: `9b86174a3ea405278f7f1d136456f29d4f9213c82f0069591a33d2fbda6824e7`
- `proot/loader`: `ef18c93524913172a5858f62945233c31a63e729ff21635a797a2703dba003a2`
- `libtalloc.so.2.6.0`: `71983028b0c38e5e3efe635a3c249724d6af73dfee7c40731430b397599e6cb5`
- `libandroid-shmem.so`: `84475798e07c8174dbbfaec70a827fdb02f19ffa69a589380c13e7507fd0e731`

**One modification:** Android only extracts APK native libraries named
`lib*.so`, so libtalloc ships as `libtalloc.so` while PRoot's DT_NEEDED says
`libtalloc.so.2`. `scripts/fetch-proot.sh` patches that DT_NEEDED string in
place to `libtalloc.so` (shorter, NUL-padded). Patched `libproot.so`
SHA-256: `b1e7e4c58043d0d2d1f995d4727952d860130e62d3eaca222f5efe72682701c7`.
Everything else is byte-identical to the upstream packages.

PRoot upstream: https://github.com/proot-me/proot (GPL-2.0).
**PRoot is not a security sandbox** — guest processes run as the app's UID.

## Downloaded at first setup (not in the APK)

| Component | Version | Licence | Source |
|---|---|---|---|
| Alpine Linux minirootfs (aarch64) | 3.24.4 | Various (MIT/BSD/GPL per package) | https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64/alpine-minirootfs-3.24.4-aarch64.tar.gz |
| Node.js | Alpine v3.24 package (24.x) | MIT | installed via `apk add nodejs` |
| npm | Alpine v3.24 package | Artistic-2.0 | installed via `apk add npm` |

Alpine minirootfs SHA-256, pinned in code and verified before extraction:
`4b14c18f7e90a063b61462ea1462a5732c154bf6adad594974fe6487cd98a8de`

## Downloaded on first public share (not in the APK)

| Component | Version | Licence | Source |
|---|---|---|---|
| cloudflared (Cloudflare Tunnel client, linux-arm64) | 2026.12.2 | Apache-2.0 | https://github.com/cloudflare/cloudflared/releases/download/2026.12.2/cloudflared-linux-arm64 |

Downloaded only when the user first taps **Share publicly** (38,129,246
bytes), pinned in code and SHA-256 verified before install; a mismatch is
deleted and refused. Pinned SHA-256:
`4dcab96c353485a9b7f3919c2762f2875560553469460c821a696b6f16e2d947`
(matches the digest published with the official GitHub release asset;
verified by the maintainer 2026-12-27). It runs inside the Alpine guest
as a separate program. The Cloudflare Quick Tunnel **service** it connects
to is a free third-party relay governed by Cloudflare's terms; NodePocket
runs no relay server. Quick Tunnels are for testing/development, have no
uptime guarantee, and links change on every start.

## Installed by the user through npm

The Express template depends on Express (MIT) and its dependencies, fetched
from the npm registry when the user taps **Install packages**. Any other
packages a user installs keep their own licences.
