# Iroha Wallet design

One look for the Electron, macOS, iOS and Android wallets. The JSON files here
are the source; `node design/generate.mjs` writes the CSS, TypeScript, Swift and
Kotlin that the apps use, and `--check` fails when they are out of date.

| File | Holds |
| --- | --- |
| `tokens.json` | Colours for both themes, gradients, crest tones, spacing, radii, type, motion |
| `icons.json` | The line icons, on a 24 × 24 field, stroke 1.8, round caps and joins |
| `stage.json` | The dawn artwork's geometry |
| `kamon.mjs` | How an ID becomes a crest, and the petal shapes |
| `features.json` | Screens, navigation groups, and what each app can do today |
| `copy.json` | Translations for native-only strings; everything else comes from `js/src/i18n` |

## Idea

Quiet Japanese paper and night sky, with one bright thing on it: the sun. Red is
for the sun, the selected place and the one main action on a screen. If two
things on a screen are red, one of them is wrong.

## Pieces

**Dawn stage.** The balance sits on it, and so does the first screen of a new
wallet. Scale the 1200 × 320 field to cover the panel (`max(width/1200,
height/320)`), anchored bottom right, clipped to `radius.stage`. Paint in this
order: sky gradient, stars (dark theme only), sun glow, sun, mist bars in the
sky's lower colour, then the seigaiha waves back row first, filling each scale
with `wave-fill` before stroking its rings with `wave-line` at 1.2. On first
appearance the sun rises 84 units while fading in over `motion.sunrise`. Text
stays in the upper left, above the waves and clear of the sun. Mirror the
artwork in right-to-left languages. On a stage narrower than 580 points make it
at least 330 tall and rest the Send and Receive buttons on the waves at the
bottom, side by side, so the sun shows between them and the balance.

Behind an amount a star reads as a decimal point. Draw stars only in the last
40 % of the stage, away from the balance, and none on a stage narrower than 580
points. The tight tracking of `display` is for digits only: leave the marks
between them at normal spacing on both sides, or a comma touches the next digit.

**Crest (kamon).** Every asset and account has one, drawn from its ID, so people
can recognise it at a glance. There are only a few hundred, so two IDs can share
one. A crest is never a check of identity and never appears without the name or
ID beside it. Hide it from screen readers. Draw on a 64 × 64 field centred on the
origin: the field disc (r 32); a ring at r 28.5, 1.4 or 3 wide, unless the frame
is `none`; the petals, rotated evenly and scaled 0.94 (1.08 with no frame); then a
centre dot (r 3.6) or ring (r 3, 1.6 wide). Sizes: 26, 40, 56.

**Balance.** `type.display`, tabular figures, whole part in `text-strong`,
decimals in `text-muted`. The unit follows with its small crest.

**Primary button.** `gradient.accent` with white bold text, height 44 (52 on the
stage, radius 16), and a soft glow of the gradient's first colour. One per
screen. Everything else is `surface-raised` with a `border` line.

**Activity row.** Crest of the other account with a 20-point direction badge at
its lower end corner, name over ID, amount over time at the far end. Received
amounts are green with `+`; sent amounts are plain with `−`; a rejected transfer
carries no sign, because nothing moved.

**Navigation.** The selected item has a tinted row and its icon sits in a small
tile filled with `gradient.accent`. On wide windows this is a 232-point sidebar;
on phones it is a bottom bar of Wallet, Send, Receive and More.

**Panels.** `surface-raised`, `radius.panel`, one `border` line, no shadow. Only
menus and sheets cast one.

**Petals.** A slow drift of sakura behind everything, never over text, and a still
frame when the system asks for reduced motion.

## Rules

- Use tokens, never literal colours. Text meets 4.5 : 1 in both themes.
- Sora for Latin text and figures; the system font for scripts Sora lacks.
- Touch targets are at least 44 points (48 dp on Android).
- Respect reduced motion, larger text, right-to-left and screen readers.
- Say plainly what happened. Preview data is always labelled as sample data.
