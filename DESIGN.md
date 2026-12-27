# NodePocket design system (locked)

Source: approved mockup v1 (8 screens, dark developer look), approved by
Bishal 2026-12-27. Changes need Bishal's approval and an update here in the
same change. Tokens live in code in `Ui` (MainActivity.kt); screens must use
them, not hard-coded per-screen colours.

## Tokens
- Background `#0B0E11`, surface `#1A2027`, surface-2 `#242C34`, border `#262F38`
- Text `#F2F5F3`, muted `#9AA7A0`
- Primary green `#2FBF71`, light green `#4ADE80`, on-green `#07130C`
- Warning amber `#FBBF24`, danger red `#F87171`
- Solid flat colours only, no gradients (updater card: frosted translucent
  surface per standing app rule)
- Type: system sans (Inter-like), monospace only for logs/code
- Scale: title 19sp medium, screen headline 20sp, body 15sp, secondary 13–14sp;
  smaller/lighter, never oversized bold
- Cards 16dp radius, buttons 14dp radius, 50dp min height, 16dp screen margins,
  8dp spacing rhythm, 48dp touch targets
- Status: grey = stopped/not set up, amber = working, green = running/ready,
  red = error; colour always paired with a text label

## Navigation rules
- One Back press = exactly one step back; only root Back exits
- Preview Back walks web history first, then one step back
- Bottom nav (Projects / Settings) only on root screens, never covering content
- Settings minimalist: simple rows, no heavy bold blocks
- One main action per screen state; no duplicate controls
