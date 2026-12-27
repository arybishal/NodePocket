# NodePocket

**Build and test a Node.js website from your phone. No computer. No terminal commands.**

NodePocket is a free, open-source Android app for people who only have a phone
and want to learn/build with Node.js. You tap buttons — the app hides the
Linux environment, Node.js/npm installation, server process, ports, logs and
common errors behind plain language.

## The golden path

1. **Set up Node.js** — downloads a small Alpine Linux environment
   (checksum-verified), installs Node.js + npm inside it, tests them.
2. **Create Express website** or **Import folder** — a ready template, or
   your own Node.js project folder made somewhere else (copied in,
   `node_modules` skipped). Open **Files** to view/edit code.
3. **Install packages** — real `npm install`, streamed log.
4. **Run server** — real Node.js process on `127.0.0.1`, foreground-service
   notification with Stop.
5. **Preview** — your website in an in-app WebView.
6. **Share publicly** (optional) — creates a public link anyone can open
   from any country/phone/network, with optional password, QR code and a
   visitor log. Stop sharing any time; stopping the server stops sharing.
7. **Stop** — kills the process tree and verifies the port is free.

## Status

v0.1.0 (proof-of-concept) was **verified on a real phone**: setup, Express
install, Run, Preview and API reply all passed. v0.2.0 adds folder import,
multiple projects, files/code view+edit, auto-shown app and npm package
updates, a new icon, and a complete minimalist redesign with
Light/Dark/System themes. v0.3.0 adds **public link sharing** (below) and
hardens the app updater. v0.3.1 fixes the update card itself (it could
collapse to a one-line pill): proper card, scrollable what's-new list,
in-app download with progress/cancel, checksum-verified before install.
ZIP import/export and more templates are planned next.

## Public link sharing (zero budget)

While a server is running, **Share publicly** creates a link like
`https://random-words.trycloudflare.com` that anyone can open in a browser
from anywhere — the visitor installs nothing. How it works, honestly:

- Your phone is behind NAT, so there is no direct public IP. Instead the
  app opens an outbound **tunnel** to a free relay; visitor requests travel
  back down the tunnel to the Node server on your phone.
- The relay is **Cloudflare Quick Tunnel** (free, no account, no domain).
  We run no server and pay nothing — zero budget. That also means the
  relay is a third-party free service: it can change or stop, the link is
  new every time you share, and there is **no uptime guarantee**. For
  testing and sharing, **not production hosting**.
- The tunnel tool (`cloudflared`, Apache-2.0) is **not in the APK**. It
  downloads once (~38 MB) the first time you share, from Cloudflare's
  official GitHub release, pinned version + SHA-256 verified.
- Between tunnel and your app sits NodePocket's **guard proxy**: optional
  visitor password, visitor request log, rate/size limits (25 MB uploads,
  32 concurrent visitors). WebSocket upgrades pass through.
- Sharing only starts when you tap it, never by itself. Your phone and
  internet must stay on; sharing uses battery and data. Stop sharing, or
  stop the server, and the link dies.
- The tunnel provider sits behind a small interface in code
  (`TunnelProvider` in `Sharing.kt`) so the relay can be swapped if the
  free service changes.

Requirements: Android 9+ (API 28), **arm64-v8a** phone. Setup needs internet
(roughly 40–60 MB download, about 200 MB storage — estimates) and about
500 MB free space. After setup, running/preview work offline.

## Honest limits

- For learning, building and testing — **not production hosting**. The
  server listens only on `127.0.0.1` (this phone) until you explicitly
  share it publicly; a shared link dies with your phone/internet and has
  no uptime guarantee.
- Not every npm package works on Android, especially packages with native
  binaries or install scripts that expect desktop Linux.
- **Only run code you trust.** Project code runs with the app's own
  permissions. The Linux layer (PRoot) is a compatibility tool, **not a
  security sandbox**.
- A running server uses battery; the notification explains why it exists.
- Uninstalling deletes projects unless you copy them out first.

## How it works

- Native Android app, Kotlin + plain Views, no AndroidX/Compose dependencies.
- PRoot (bundled in the APK as native libraries so Android extracts them
  executable — see `scripts/fetch-proot.sh`) runs an Alpine Linux rootfs
  downloaded at first setup from the official Alpine CDN and verified
  against a pinned SHA-256.
- `apk add nodejs npm` inside Alpine gives a real Node.js and real npm.
- The project folder is bind-mounted into the guest; npm and Node run there.
- Cleartext HTTP is allowed only for `127.0.0.1` preview; everything else
  is HTTPS. No account, no ads, no tracking.

Details: [docs/RUNTIME.md](docs/RUNTIME.md) ·
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) · [DESIGN.md](DESIGN.md)

## Build

```sh
sh scripts/fetch-proot.sh   # pinned PRoot/libtalloc/libandroid-shmem, hash-verified
python3 build.py            # aapt2 + kotlinc + d8 + zipalign + apksigner
```

`build.py` expects the Android SDK/JDK/Kotlin compiler paths used by the
maintainer and a release keystore **outside** the repo
(`~/workspace/nodepocket-keys/`). Adjust paths for your machine. Signing
keys and passwords are never committed (see `.gitignore`).

## Licence

GPL-3.0-or-later — see [LICENSE](LICENSE). Bundled/downloaded components
keep their own licences; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
