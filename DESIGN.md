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

## Dialogs, banner, nav (v0.3.2 — 18-error fix)
- **No platform AlertDialogs.** Every dialog is the app's own themed card:
  `Ui.cardColor()` bg, 20dp radius, hairline border, title 17sp medium
  `TEXT`, body 14.5sp `MUTED` (contrast ≥4.5:1 both themes), explicit
  window width min(92% screen, 360dp), height wrap capped by an internal
  scroll (~55% screen), dim 0.45. Buttons: primary full-width on top,
  secondary row below, sentence case (Got it / Cancel), always visible.
- Choice dialogs (Appearance): custom radio rows — ring + filled dot in
  theme tokens, selected row on Surface-2 with border, whole row ≥52dp
  tappable, selected state in content description.
- **No system toasts.** Messages use the in-app themed banner (Surface-2
  card, `TEXT`, above bottom nav, auto-dismiss). System toast text/icon
  cannot be themed.
- Primary button text is always on-primary (white on black in Light,
  black on white in Dark); disabled text darkened for contrast
  (`#595959` Light / `#A3A3A3` Dark). Flat: no elevation/state animator.
- Bottom nav: drawn vector icons (folder = Projects, gear = Settings)
  above labels, tinted `TEXT` selected / `MUTED` unselected, ≥52dp targets.
- Back: 48×48dp target, 34sp glyph. Project header capitalises an
  all-lowercase name for display only; the stored name never changes.
- Settings: grouped section cards (General / Environment / More) with
  chevron `›` on tappable rows only; footer note + version anchored at
  the bottom via flexible space — no empty void.
- Icon v0.3.2: bolder pocket (8-unit strokes), vertical node chain
  (small node linked to main node) — the old side-dot pair read as cat
  ears/eyes at small size. Monochrome/notification: pocket + single node,
  thick strokes.

## Liquid Glass v3 glass-style (v0.3.2)
- Source: Mr. Pattern's LiquidGlassKit v3.0.0 (FileSpace-verified tokens).
  NodePocket is plain Views, so kit rule R0 Views equivalent applies:
  **glass-style** with the SAME numeric values, never labelled true
  refraction, no lighter values.
- Tokens: SurfaceAlpha 0.62, Fallback 0.94, Card 0.96, Panel 0.92,
  Chip 0.94, Dialog 0.97, Highlight 0.35; surface base light `#FAFAFA`,
  dark `#121212`; border 1dp (dark white 0.22, light black 0.10);
  specular rim white 0.45, 1.5dp, fading down the top edge; shadow 0.
- Shapes: card 20dp, panel 24dp, dialog 20dp, nav/banner/buttons pill
  999dp, nav indicator readable tint pill (dark tint Light / light tint Dark; surface@0.92 was invisible on Light, kit contrast rule). Header: glass panel inset 16dp, 56dp min, 20sp title — never edge-clipped. Scrollbars hidden. Ripples clipped to surface shape.
- No recorded backdrop sibling exists in this Views layout and blurring
  a View blurs its own text, so there is no real backdrop blur; surfaces
  are translucent tint + border + rim (`GlassDrawable`, pure drawing,
  safe before first frame). Never blur over WebView preview content.
  API <31: surface tint falls back to 0.94. Glass off: tint 0.97, rim off.
- Settings → Liquid Glass: kit switch (track 51×31, on `#30C453`@0.62,
  thumb 27 white@0.94) + intensity slider 0.4–1.6 default 1.0
  (fill `#0A84FF`); persisted, corrupt/NaN-safe. Intensity scales rim
  strength (exact 0.45 at 1.0) and the blur-radius token.
- Contrast with alpha composited over the theme background: Light text
  ≥18.1:1, muted ≥5.5:1; Dark text ≥18.9:1, muted ≥7.5:1; primary
  ≥15.5:1 — all above 4.5:1 in both themes.
- Launch audit: cold-start init (log, reconcile, theme/glass prefs,
  project list, updater check) is guarded with plain fallbacks; no
  glass effect runs before the first frame.
