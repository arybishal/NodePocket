# Runtime: PRoot + Alpine

## Why
Embedded Node (nodejs-mobile) cannot give a real runtime `npm install`
experience. A cloud runner costs money and needs accounts. PRoot + Alpine
gives a real Linux userland, real Node.js and real npm on-device, no root.

## Android W^X constraint
Apps targeting API 29+ cannot `exec()` files from writable app storage.
Only code inside the APK may run directly. Therefore PRoot and its loader
ship in `jniLibs/arm64-v8a/` as `libproot.so` / `libprootloader.so` (plus
`libtalloc.so`, `libandroid-shmem.so`) with `extractNativeLibs=true`, so
Android extracts them executable into `nativeLibraryDir`. Guest binaries
(Alpine/Node) live in app storage and are executed through PRoot's loader
mechanism (`PROOT_LOADER` points at the extracted loader).

Environment for the PRoot child is built from scratch (inherited
`LD_PRELOAD`/`CLASSPATH` etc. cleared): `PROOT_LOADER`, `PROOT_TMP_DIR`,
`LD_LIBRARY_PATH=<nativeLibraryDir>`, `PROOT_NO_SECCOMP=1` (seccomp
acceleration breaks on some Android kernels; ptrace-only is slower but
compatible).

## Guest invocation
```
libproot.so --link2symlink -0 -r <filesDir>/rootfs \
  -b /dev -b /proc -b /sys \
  -b <filesDir>/projects/express-website:/root/project \
  -w /root/project \
  /usr/bin/env -i HOME=/root PATH=... TERM=xterm LANG=C.UTF-8 \
  PORT=<port> HOST=127.0.0.1 /bin/sh -lc '<command>'
```

## Setup stages (resumable, no fake success)
1. Free-space guard (~500 MB).
2. Download Alpine minirootfs 3.24.4 (HTTPS, Range resume into `.part`).
3. Verify pinned SHA-256; mismatch deletes the file and errors plainly.
4. Extract with the built-in safe tar extractor into `rootfs.tmp`, then
   rename into place (path traversal, absolute paths and symlink-redirected
   writes blocked; entry/size caps; exec bits preserved).
5. Configure `resolv.conf`, `hosts`, apk repositories (main + community).
6. `apk add --no-cache nodejs npm` with streamed log.
7. Health check `node -v && npm -v`; versions stored and shown.
Each stage checks its real artifact/marker before being skipped on retry.

## Server lifecycle
- Auto-picked free port (or a chosen one), `PORT`/`HOST=127.0.0.1` env.
- Foreground service (specialUse) with Stop notification action.
- Readiness: HTTP probe of `127.0.0.1:<port>` until answer, process exit,
  or 60 s timeout → plain-language error from the log tail.
- Stop: SIGTERM to the whole descendant tree (via `/proc` ppid scan),
  grace, SIGKILL survivors, then verify the port can be re-bound.
- Reopen reconciles state: a dead process never shows as Running.

## Security honesty
PRoot is a ptrace-based compatibility layer, **not a sandbox**. Guest code
runs as the app's UID with the app's permissions. The UI says "Only run
code you trust" before setup and in Settings/About. Nothing auto-runs:
install and run happen only on explicit taps. Preview WebView has no
JavaScript bridge, file access off, cleartext only for `127.0.0.1`.
