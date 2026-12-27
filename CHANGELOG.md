# Changelog

## v0.3.3 — Final polish: header, smoothness, security (2026-12-27)

### Fixed
- Top header pill touched/clipped at both screen edges: now inset
  16dp like content, 56dp min height, 20sp title, glass panel shape.
- Project card name displays capitalised ("Pagebridge"); stored name
  untouched.
- Settings scrollbar bar overlapping cards: scrollbars hidden
  app-wide, no layout shift.
- Bottom-nav selected indicator invisible in Light: readable tint
  both themes (kit contrast rule).
- Home empty void: trust note card anchored at bottom.
- Touch ripples clipped to cards/rows/buttons/nav shape.

### Performance / smoothness
- Settings storage sizes computed in background + cached (was walking
  the whole rootfs/projects on the UI thread every render).
- Glass drawable: cached geometry/shader, zero allocation in draw.

### Security
- Preview WebView locked to 127.0.0.1/localhost navigation; file-URL
  access off, Safe Browsing on, still no JS bridge.
- Share password cookie now Secure + HttpOnly + SameSite=Lax.
- Audit checked OK: exported components (launcher only), FileProvider
  (cache/updates only), cleartext localhost-only, allowBackup off,
  updater digest/package/version verify, import traversal guards,
  .env masking, guard proxy limits, never auto-share.

## v0.3.2 — Liquid Glass v3 glass-style + 18 UI errors fixed (2026-12-27)

### Added
- **Liquid Glass v3 glass-style** (Mr. Pattern's kit, exact tokens):
  translucent tint + 1dp border + specular rim on cards, panels,
  dialogs, bottom-nav pill, banner and buttons; Light/Dark/System.
  Views equivalent — labelled glass-style, not true refraction.
- Settings → Liquid Glass: on/off switch + intensity slider
  (0.4–1.6), persisted safely.
- **Launch audit**: cold start, theme/glass prefs (corrupt/NaN-safe),
  project list and update check are guarded — no crash on app open.

## v0.3.2 — 18 UI errors fixed (2026-12-27)

Bishal's screenshots (imported-project dialog, Settings Appearance dialog)
showed 18 UI errors; he ordered all 18 fixed in v0.3.2.

### Fixed
- **Dialogs ignored the app theme** (dark grey box, black title/body/
  buttons in Light theme): every platform AlertDialog replaced with the
  app's own themed dialog card — theme colours both modes, rounded 20dp,
  explicit window width min(92% screen, 360dp), height capped with
  internal scroll, gentler dim (0.45), sentence-case buttons
  (Got it / Cancel) always visible. Covers trust, import progress/error,
  share explanation, rename, delete, reset, unsaved changes, npm result,
  package-update confirm.
- **Appearance picker**: custom radio rows (ring + filled dot in theme
  colours, selected row highlighted, whole row tappable) — selected state
  was black-on-dark and invisible.
- **Primary button text** audited: always on-primary (white on black in
  Light, black on white in Dark), flat rendering; disabled text darkened
  for contrast in both themes.
- **System toasts replaced** with an in-app themed banner (readable text,
  no tiny unclear icon) for import/save/copy/update/error messages.
- **App icon simplified**: bolder pocket outline, vertical node chain
  instead of the side-dot pair that read as cat ears at small size;
  monochrome + notification icons thickened (pocket + single node).
- **Project header**: all-lowercase names display capitalised (stored
  name unchanged), larger title.
- **Back button**: 48×48dp touch target, larger glyph.
- **Bottom nav**: folder/gear icons above Projects/Settings labels,
  selected state by colour + weight.
- **Settings**: grouped section cards (General / Environment / More),
  chevron on tappable rows only, footer anchored — no empty void.

## v0.3.1 — update card fix (2026-12-27)

Bishal's report: the update still showed as one line/pill and could not be
started from it; the next update must show a proper card, features visible
by scrolling, in-app download, in-app update.

### Fixed
- **Update card collapsed to a one-line pill.** Root cause: the card set
  layoutParams on its content view but never sized the Dialog window
  (`dialog.window.setLayout(...)` was never called); a Dialog window does
  not take its size from content layoutParams, so the window collapsed and
  the buttons were unreachable. The window is now sized explicitly:
  width min(92% of screen, 360dp), height min(80% of screen, 560dp).
- **Card redesign**: title + version/size line, ALL what's-new features in
  a vertical scroll list (bullets parsed whole from release notes, wrapped
  lines joined, markdown cleaned — no more one-at-a-time swipe), fixed
  footer that long notes can never push off-screen: **Download and
  install**, Later, Skip this version. Same card from the background
  check and Settings → App update.
- **In-app download**: progress bar with % and MB, Cancel download, plain
  error with Try again. Downloads go to a `.part` file first; a cancelled
  or failed download never looks installable.
- **Verified before install**: exact GitHub asset size, SHA-256 digest
  when GitHub publishes one, and the archive must really be NodePocket at
  the expected newer version — otherwise it is deleted and explained,
  never installed.
- **Install-permission flow**: if Android has not allowed NodePocket to
  install updates yet, the card explains it, **Allow installs** opens the
  right Android settings page, and **Install update** afterwards reuses
  the verified download instead of downloading again.

### Known limits
- Install v0.3.1 manually once (the broken card in older versions cannot
  fix itself). The fixed card proves itself at the next release after
  v0.3.1 — static/host-verified only until then and Bishal's phone test.

## v0.3.0 — public link sharing (2026-12-27)

Bishal's order: a project hosted on the phone should be shareable by one
link that anyone can open from anywhere, zero budget, open source. Plan:
`NodePocket-PUBLIC-LINK-PLAN.md` (approved 2026-12-27).

### Added
- **Share publicly**: while a server runs, one tap (after an explanation
  dialog) creates a public `https://*.trycloudflare.com` link via a free
  Cloudflare Quick Tunnel — no account, no domain, no router port, visitor
  installs nothing. Copy / Share sheet / QR code, visitor request count +
  last-5 log, Stop sharing. Notification shows "sharing publicly" with
  Stop sharing + Stop server actions. Stopping the server stops sharing;
  reopening never shows a dead link as live; sharing never auto-starts.
- **Guard proxy** between tunnel and your app: optional visitor password
  (session cookie, login rate limit), per-request gating, visitor log,
  limits (25 MB request body, 32 concurrent, 600 requests/minute),
  WebSocket upgrade passthrough, clean "sharing stopped" page.
- **On-demand tunnel tool**: cloudflared 2026.12.2 (Apache-2.0) downloads
  once on first share (~38 MB, progress + cancel + resume), pinned
  SHA-256 verified before install, run inside the PRoot guest with an
  empty config (no inherited named-tunnel config). Default protocol
  first; on failure one automatic retry with `--protocol http2`, told
  plainly. 30-second link timeout with plain error + log.
- Tunnel provider behind a small `TunnelProvider` interface so the free
  relay can be swapped if it changes. README/DESIGN/notices state the
  honesty limits: third-party free relay, link changes every share, no
  uptime guarantee, not production hosting.

### Fixed
- **App updater auto-show**: v0.1.0 did not show the v0.2.0 card on open.
  Root cause: it only checked in `onCreate`; with `singleTop`, reopening
  a live activity runs `onResume`, so no check happened, and failures
  were silent with no retry. Now checks on open and resume (throttled:
  15 min after success, 2 min after failure), logs every check result,
  never stacks/duplicate-shows a card in one session, and prefers the
  exact `NodePocket-vX.Y.Z.apk` asset. (Installed v0.1.0 cannot be
  patched; it needs one manual update or Settings → App update.)

## v0.2.0 — import your own project + complete redesign (2026-12-27)

Bishal's orders: open/view Node.js projects made elsewhere (folder import),
auto-show app + package updates, new icon, complete minimalist redesign
with Light/Dark/System themes. v0.1.0 was phone-proven (setup, Express
install, Run, Preview "It works!", API reply); this version keeps that
environment and project data intact on update.

### Added
- **Folder import**: Projects → Import folder → Android folder picker.
  The folder is copied into NodePocket (original untouched), progress +
  cancel, `node_modules/` and `.git/` skipped with a plain note, limits
  5,000 files / 500 MB with plain refusal and no half project left behind,
  project-root detection (`package.json` at root or in exactly one child
  folder), duplicate-name suffixes, invalid `package.json` keeps the
  project with Install/Run off and the reason shown. Imported code never
  auto-runs; trust warning on first open.
- **Multiple projects**: home lists every project (v0.1.0 Express website
  migrates in place, no data loss), create more Express templates with
  unique names, rename, delete with confirmation (blocked while running).
- **Files + code view/edit**: breadcrumb file list (folders first, sizes,
  `node_modules` hidden by default), text editor with monospace, wrap
  toggle, Save + unsaved-changes Back guard, 512 KB/binary guard,
  `.env` masked until revealed.
- **Run imported projects**: start command detection (`npm start` →
  `npm run dev` → `main` → `server.js`/`index.js`/`app.js`), shown on the
  project screen; `PORT`/`HOST=127.0.0.1` passed as before; hardcoded-port
  failure explains `process.env.PORT` plainly. One server at a time with a
  clear message naming the running project.
- **App updates auto-show**: background check on every open shows the
  frosted update card automatically when a newer GitHub Release exists
  (swipeable what's-new, Download and install, Later, Skip this version —
  skip respected by background checks, manual Settings check ignores it).
- **npm package updates auto-show**: per project, `npm outdated` check
  (cached 6 hours, silent offline, never blocks Run/Preview) shows
  "N package updates available" with current → latest list. One tap
  **Update packages** runs `npm update` within `package.json` ranges;
  beyond-range majors need an explicit confirm dialog listing them.
  Nothing installs without the user's tap.
- **Complete redesign**: minimalist Light + Dark + System themes
  (Settings → Appearance, persisted, applies immediately), white/black
  in Light, black/white in Dark, hairline borders, one primary action per
  state, titles on the content grid, readable disabled states, themed
  dialogs/update card/logs/code. See DESIGN.md.
- **New app icon**: white background, black pocket + node mark, adaptive
  + round + monochrome variants, matching notification icon.

### Fixed (from v0.1.0 phone screenshots)
- Screen titles inset/misaligned with cards.
- Run server enabled before packages were installed (now disabled until
  installed; only one primary action per state).
- Disabled/installing button text near-black and unreadable.
- Excess dead empty space on home (project list now fills it).

### Known limits
- Static-verified only until Bishal's phone test of v0.2.0.
- Folder import copies; later edits in the original folder do not sync.
- Not every npm package works on Android (native binaries especially).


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
