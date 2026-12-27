# Changelog

## v0.1.0 — proof-of-concept (2026-12-27)

First build. The gate it must pass on a real phone: setup → Node/npm
versions → Express template → install packages → Run → Preview → Stop →
reopen with correct state.

### Added
- First-run setup: Alpine Linux 3.24.4 minirootfs download over HTTPS with
  resume, pinned SHA-256 verification, safe tar extraction (path-traversal
  and symlink-escape guards), `apk add nodejs npm` via bundled PRoot,
  `node -v` / `npm -v` health check, progress steps, plain-language errors,
  retry/resume, low-storage guard.
- Bundled Express website template project (respects `PORT`/`HOST`).
- Install packages button: real `npm install` with streamed log.
- Run/Stop: real server process, auto free port, `HOST=127.0.0.1`,
  foreground-service notification with Stop action, HTTP readiness probe,
  process-tree kill with port-free verification, state reconciliation on
  reopen (no fake Running).
- Preview: in-app WebView of `http://127.0.0.1:<port>/`, cleartext allowed
  for localhost only, no JavaScript bridge, refresh, web-history Back.
- Logs screen with copy/clear and plain-language error translation
  (port in use, missing module, syntax error, storage full, npm network,
  permission blocked).
- Settings: environment status/versions/storage, verify environment,
  reset environment (projects kept), About & licences, safety note
  (PRoot is not a sandbox — only run code you trust).
- In-app updater: Settings check + silent background check on open,
  fixed-size frosted glass card with swipeable feature list from GitHub
  release notes, in-app download and install; offline never blocked.
- Navigation: one Back press = one step back; only root Back exits.
- arm64-v8a, Android 9+ (API 28), target SDK 35, dark UI from the approved
  mockup (DESIGN.md).

### Known limits
- Not yet phone-verified; static checks only.
- One template project; no editor, ZIP import/export or multiple projects yet.
- Not every npm package works on Android (native binaries especially).
