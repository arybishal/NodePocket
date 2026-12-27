# NodePocket design system (locked)

Bishal orders 2026-12-27: complete minimalist redesign with Light, Dark and
System themes (supersedes the dark mockup look and the brief white-only
instruction). Changes need Bishal's approval and an update here in the same
change. Tokens live in `Ui` (MainActivity.kt); screens must use them, never
hard-coded per-screen colours.

## Tokens
| Role | Light | Dark |
|---|---|---|
| Background | `#FFFFFF` | `#000000` |
| Surface / card | `#FFFFFF` | `#0A0A0A` |
| Surface-2 (logs, quiet fills) | `#F5F5F5` | `#171717` |
| Border (hairline) | `#E5E5E5` | `#262626` |
| Text | `#111111` | `#FFFFFF` |
| Muted | `#666666` | `#A3A3A3` |
| Primary button | black bg, white text | white bg, black text |
| Secondary button | white bg, hairline border, black text | black bg, hairline border, white text |
| Disabled | `#F0F0F0` bg, `#8A8A8A` text | `#1F1F1F` bg, `#737373` text |
| Accents (small only) | green `#15803D`, amber `#B45309`, red `#B91C1C` | green `#4ADE80`, amber `#FBBF24`, red `#F87171` |

- Solid flat colours only, no gradients, no coloured surfaces, no emoji icons.
- Status colour is a small accent (dot/text) always paired with a text label.
- Theme: Settings → Appearance → Light / Dark / System (default System),
  persisted, applies immediately; status/navigation bars and icons adapt.
  Update card is frosted white in Light, frosted near-black in Dark.
- Type: system sans, smaller/lighter — title 18sp medium, headline 19sp,
  body 15sp, secondary 12–14sp; monospace only for logs/code.
- Cards 14dp radius hairline border, buttons 12dp radius 50dp min height,
  16dp screen margins, one alignment grid (titles align with cards),
  touch targets ≥48dp, generous whitespace.

## Structure
- Projects home: header + environment line, project cards (name, status,
  packages state), Import folder (primary) + Create Express website
  (secondary), small trust note at the bottom.
- Project: status card, one contextual primary action
  (Install packages → Run server → Stop server), secondary rows
  (Preview + Share publicly when running, Files, Logs, Rename, Delete),
  package-updates card auto-shown when npm updates exist.
- Public sharing (v0.3.0): explanation dialog before every share (anyone
  with the link, phone+internet stay on, link changes, free tunnel no
  uptime promise, battery/data, optional password). Sharing card: link
  (selectable), QR (always black on white with quiet zone, both themes —
  scanning needs contrast), Copy/Share, visitor requests + last-5 log,
  Stop sharing as the card's primary action. Download/start states show
  progress + Cancel; errors are plain-language cards, never fake links.
  Notification title becomes "… — sharing publicly" with Stop sharing +
  Stop server actions.
- Files: breadcrumb, folder/file rows with sizes, node_modules hidden by
  default. Code: mono editor, wrap toggle, Save, .env masked until revealed.
- Preview: slim URL bar + Refresh, website fills the rest.
- Settings: minimalist grouped rows; crowded choices in dropdowns/dialogs.
- Update card (v0.3.1): explicit Dialog window size — width min(92%
  screen, 360dp), height min(80% screen, 560dp); never size a dialog by
  content layoutParams alone (that collapsed the card to a one-line pill
  on Bishal's phone). Frosted theme card, title + version/size, all
  features in a vertical scroll list (flexible middle), fixed footer
  (Download and install / Later / Skip this version) always visible.
  Download shows progress bar + %/MB + Cancel; errors plain with retry.
- Bottom nav: Projects / Settings on root screens only, never covering content.

## Navigation rules
- One Back press = exactly one step back; only root Back exits
- Files Back goes one folder up; code Back guards unsaved changes;
  Preview Back walks web history first
- One main action per screen state; no duplicate controls

## Icon
Original adaptive icon: white background, black pocket outline with a node
motif (filled circle + connecting lines/dots), no text, no gradient.
Round + monochrome (themed) variants included; notification icon matches.
