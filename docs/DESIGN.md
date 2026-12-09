# PlusKey Utility — Design System & Tokens

> **Source:** Stitch project `"Plus Key Android Utility"` (`projects/4993661582895526606`), design system `"Plus Key — Design System"` (`assets/canvas_node_node_4038706999269186960`), verified across all 15 screens in the project.
>
> **Precedence rule:** Visual tokens (colors, typography, spacing, shapes, elevation, motion, and component layout) come from this file and the Stitch screens. App behavior, slider bounds, permissions, status honesty rules, and copy constraints come from `AGENTS.md`. Do not copy HTML or Tailwind into the app — translate these tokens directly to Jetpack Compose Material 3.

---

## 1. Visual Direction

- **Style:** Material 3 (Material You), calm, airy, utilitarian — feels native to Android Settings rather than a consumer app.
- **Accent:** Single deep teal seed (`#00796B`) with cool neutral tonal surfaces.
- **Hierarchy:** Tonal surface layering (`surface` -> `surfaceContainerLow` -> `surfaceContainer`) instead of drop shadows.
- **Navigation:** Top app bar only (optional back arrow or overflow menu). No bottom navigation bar and no floating action button.
- **Viewport & Insets:** Android phone portrait (1080 × 2400 px; 360 × 800 dp logical), edge-to-edge with transparent status bar and gesture navigation inset.
- **Themes:** Both Light and Dark themes supported, with a Light/Dark toggle icon button in the Home top bar and "Follow system theme" in the Home overflow menu (per `AGENTS.md` §11).

---

## 2. Colors

All Material 3 color roles are derived from the deep teal seed `#00796B`, plus semantic status roles (`ready`, `warning`, and `error`) using muted tonal containers with high-contrast foreground text.

> **Note on Stitch prose vs. tokens:** The Stitch design system overview prose mentions `#206A5F` / `#9DD1C6`, whereas the Stitch YAML token table, JSON schema, and every generated screen's `tailwind.config.js` consistently use `#00796B` (light `primary`) and `#80CBC4` (dark `primary`). The canonical screen/YAML values below are the source of truth.

### 2.1 Material 3 Color Scheme Tokens

| Role (Stitch token) | Compose `ColorScheme` property | Light Hex | Dark Hex |
|---|---|---|---|
| `primary` | `primary` | `#00796B` | `#80CBC4` |
| `on-primary` | `onPrimary` | `#FFFFFF` | `#003730` |
| `primary-container` | `primaryContainer` | `#B2DFDB` | `#005047` |
| `on-primary-container` | `onPrimaryContainer` | `#003730` | `#B2DFDB` |
| `secondary` | `secondary` | `#4A635E` | `#B0C4BF` |
| `on-secondary` | `onSecondary` | `#FFFFFF` | `#1C3530` |
| `secondary-container` | `secondaryContainer` | `#DCE5E2` | `#273A36` |
| `on-secondary-container` | `onSecondaryContainer` | `#233834` | `#CDE0DB` |
| `tertiary` | `tertiary` | `#326677` | `#9CCEE2` |
| `on-tertiary` | `onTertiary` | `#FFFFFF` | `#003543` |
| `tertiary-container` | `tertiaryContainer` | `#D2EBF4` | `#144D5D` |
| `on-tertiary-container` | `onTertiaryContainer` | `#143D4B` | `#D2EBF4` |
| `error` | `error` | `#B3261E` | `#E57373` |
| `on-error` | `onError` | `#FFFFFF` | `#490006` |
| `error-container` | `errorContainer` | `#FCE8E6` | `#441E1E` |
| `on-error-container` | `onErrorContainer` | `#6B1D1B` | `#F9DEDC` |
| `background` | `background` | `#FFFFFF` | `#121414` |
| `on-background` | `onBackground` | `#1C1F1E` | `#E4E8E7` |
| `surface` | `surface` | `#FFFFFF` | `#121414` |
| `on-surface` | `onSurface` | `#1C1F1E` | `#E4E8E7` |
| `surface-variant` | `surfaceVariant` | `#E2E8E7` | `#2A2F2E` |
| `on-surface-variant` | `onSurfaceVariant` | `#555C5A` | `#A2AAA8` |
| `surface-dim` | `surfaceDim` | `#DFE3E2` | `#121414` |
| `surface-bright` | `surfaceBright` | `#FFFFFF` | `#2A2F2E` |
| `surface-container-lowest` | `surfaceContainerLowest` | `#FFFFFF` | `#0C0E0E` |
| `surface-container-low` | `surfaceContainerLow` | `#F3F5F5` | `#1B1E1E` |
| `surface-container` | `surfaceContainer` | `#EAEFEF` | `#222626` |
| `surface-container-high` | `surfaceContainerHigh` | `#E2E8E7` | `#2A2F2E` |
| `surface-container-highest` | `surfaceContainerHighest` | `#D9E0DF` | `#323837` |
| `outline` | `outline` | `#737A78` | `#727A78` |
| `outline-variant` | `outlineVariant` | `#C4CAC8` | `#3A403F` |
| `inverse-surface` | `inverseSurface` | `#1B1E1E` | `#FFFFFF` |
| `inverse-on-surface` | `inverseOnSurface` | `#E4E8E7` | `#1C1F1E` |
| `inverse-primary` | `inversePrimary` | `#80CBC4` | `#00796B` |

### 2.2 Semantic Status Colors (Custom Extended Colors via `CompositionLocal`)

Used exclusively for status chips, requirement checks, setup step indicators, and inline banners — always paired with a label or icon.

| Role (Stitch token) | Usage | Light Hex | Dark Hex |
|---|---|---|---|
| `ready` | Check icons on passing requirements | `#2E7D32` | `#81C784` |
| `on-ready` | Foreground on solid `ready` | `#FFFFFF` | `#003909` |
| `ready-container` | Ready chip, done step circle, "All set" card | `#E0F2E4` | `#1B3B24` |
| `on-ready-container` | Text & icon on `ready-container` | `#0B4619` | `#C8E6C9` |
| `warning` | Blocked step badge, warning emphasis | `#9A5B00` | `#FFB74D` |
| `on-warning` | Foreground on solid `warning` | `#FFFFFF` | `#4B2800` |
| `warning-container` | Needs setup chip, warning banners, blocked step card | `#FDF0E1` | `#3D2B14` |
| `on-warning-container` | Text & icon on `warning-container` | `#5A3300` | `#FFE0B2` |

> **Honest status rule (`AGENTS.md` §5):** Never display the green `ready` / `ready-container` style before the backend is in the `Listening` state (at least one real Plus Key press observed). `Unconfirmed` must not be green.

### 2.3 Alpha / Tint Usage Observed in Screens

- **Dividers inside cards/lists:** `outlineVariant` at `40%` alpha (`1 dp` hairline).
- **Selected backend / current setup step card fill:** `primaryContainer` at `25%` alpha (light) / `30%` alpha (dark), with a `2 dp` `primary` border.
- **Timing slider value pill background:** `primaryContainer` at `60%` alpha (light) / `100%` `primaryContainer` (dark), with `onPrimaryContainer` text.
- **Disabled action row background:** `surfaceContainer` at `40%` alpha.
- **Search field border (unfocused):** `outlineVariant` at `50%` alpha; focused: `primary`.

---

## 3. Typography

- **UI Font:** `Roboto` (Android system default sans-serif) across all UI surfaces.
- **Monospace Font:** `Roboto Mono` (`FontFamily.Monospace`) reserved strictly for technical output: the Diagnostics event list and the Logcat `adb` command snippets on the Set up screen.
- **Icons:** Material Symbols Outlined (`24 dp` standard list/app-bar icons, `20 dp` banner/search/copy icons, `18 dp` checklist/button/step-circle icons, `16 dp` status chip & switch-check icons).
- **Tabular numerals:** Use `fontFeatureSettings = "tnum"` on numeric counters, version values, timing slider millisecond pills, progress counts, and diagnostic timestamps.

| Token | Compose `Typography` role | Font Family | Size | Weight | Line Height | Letter Spacing | Primary Usage |
|---|---|---|---|---|---|---|---|
| `title-lg` | `titleLarge` | Roboto | `22 sp` | `400` (Normal) | `28 sp` | `0 sp` | Top app bar title |
| `title-md` | `titleMedium` | Roboto | `16 sp` | `500` (Medium) | `24 sp` | `0.15 sp` | Card headers, section headings, step titles, counter values |
| `body-lg` | `bodyLarge` | Roboto | `16 sp` | `400` (Normal) | `24 sp` | `0.5 sp` | Primary list row titles, backend status line, text input text |
| `body-md` | `bodyMedium` | Roboto | `14 sp` | `400` (Normal) | `20 sp` | `0.25 sp` | Subtitles, descriptions, checklist items, banner copy, error text |
| `label-lg` | `labelLarge` | Roboto | `14 sp` | `500` (Medium) | `20 sp` | `0.1 sp` | Buttons, segmented tabs, timing value pills |
| `label-md` | `labelMedium` | Roboto | `12 sp` | `500` (Medium) | `16 sp` | `0.5 sp` | Status chips, helper captions, step numbers, "Waiting" tags, default timing labels |
| `mono-sm` | Custom (`MonoSmall`) | Roboto Mono | `12 sp` | `400` (Normal) | `18 sp` | `0 sp` | Diagnostics event rows, Logcat ADB command snippets |

---

## 4. Layout, Spacing & Touch Targets

| Token | Value | Usage |
|---|---|---|
| `gutter-xs` | `4 dp` | Tight internal spacing (between title and subtitle, tiny gaps) |
| `gutter-sm` | `8 dp` | Section label to card gap, compact element gap |
| `card-gap` | `12 dp` | Vertical gap between stacked cards and main column blocks |
| `screen-x` | `16 dp` | Horizontal screen margin for scrollable content |
| `card-pad` | `16 dp` | Internal padding inside cards and banners (`12 dp` for compact inline banners/code blocks) |
| `gutter-lg` | `24 dp` | Bottom scroll padding, footer button spacing, empty state padding |
| `touch-min` | `48 dp` | Minimum width/height hit target for every interactive control |

### Screen Structure Conventions
- **Top App Bar:** `surface` background, `64 dp` content bar height + status bar inset (`WindowInsets.statusBars`). Home uses `16 dp` horizontal padding with trailing icon buttons (`48 × 48 dp`); sub-screens place a `48 × 48 dp` back arrow (`arrow_back`) on the left.
- **Main Content Column:** `16 dp` horizontal padding, `8 dp` top padding below top bar, `24 dp` bottom padding + navigation bar inset (`WindowInsets.navigationBars`), `12 dp` vertical spacing between cards.
- **Sticky Bottom Action Bar (Choose action):** `surface` background, `1 dp` top divider (`outlineVariant` at 40%), `16 dp` horizontal padding, `12 dp` vertical padding + navigation bar inset, full-width primary pill button.

---

## 5. Shapes & Elevation

### 5.1 Corner Radii

| Token | Value | Compose Shape | Usage |
|---|---|---|---|
| `sm` | `8 dp` | `RoundedCornerShape(8.dp)` | Text fields (e.g., Link or intent URI), checkbox corners |
| `md` | `12 dp` | `RoundedCornerShape(12.dp)` | Inline banners, monospace ADB command boxes, dropdown menus |
| `lg` | `16 dp` | `RoundedCornerShape(16.dp)` | All cards and grouped list containers |
| `full` | `9999 dp` | `CircleShape` | Buttons (filled/outlined/text/icon), status chips, switches, search bar, segmented button, app icon avatars, step number circles, progress bar track |

### 5.2 Elevation & Surface Layering

No ambient or drop shadows (`0 dp` shadow elevation everywhere). Hierarchy uses tonal surfaces and borders only:

| Surface Role | Background | Border |
|---|---|---|
| Screen canvas & Top app bar | `surface` | None |
| Filled tonal card / grouped list container | `surfaceContainerLow` | None |
| Inline info banner / ADB command box | `surfaceContainer` | None |
| Outlined card (unselected Backend card, "Before you start") | `surface` | `1 dp` `outlineVariant` |
| Selected Backend card / Current Setup step card | `primaryContainer` (25% light / 30% dark) | `2 dp` `primary` |
| Warning banner / Blocked setup step card | `warningContainer` | None |
| Error banner | `errorContainer` | None |
| All-done setup card | `readyContainer` | None |

---

## 6. Motion & Micro-interactions

Motion is crisp and utilitarian. Nothing loops or animates purely for decoration. Respect system reduced-motion settings.

| Token | Duration | Delay | Easing (`CubicBezierEasing`) | Usage |
|---|---|---|---|---|
| `state-change` | `120 ms` | `0 ms` | `(0.2f, 0f, 0f, 1f)` | Switches, button states, card selection, row ripples, tab changes |
| `surface-enter` | `250 ms` | `0 ms` | `(0.2f, 0f, 0f, 1f)` | Screen transitions, conditional panel / banner reveals |
| `surface-exit` | `150 ms` | `0 ms` | `(0.4f, 0f, 1f, 1f)` | Dismissals, exits |

---

## 7. Reusable Component Patterns

| Component | Key Styling & Structure |
|---|---|
| **Top App Bar** | Flat on `surface`, `title-lg`. Home: title `"PlusKey Utility"`, light/dark toggle icon (`light_mode` / `dark_mode`), overflow (`more_vert`). Sub-screens: `arrow_back` + screen title. |
| **Buttons** | All `>= 48 dp` height, `CircleShape`, `label-lg`. **Filled primary:** `primary` / `onPrimary`, `24 dp` horizontal padding. **Outlined:** `1 dp` `outline`, `primary` text, `24 dp` horizontal padding. **Text:** transparent, `primary` text, `16 dp` horizontal padding. **Icon:** `48 × 48 dp` `CircleShape`, `24 dp` glyph. |
| **Status Chips** | `CircleShape`, `12 dp` horizontal / `4 dp` vertical padding, `6 dp` icon-to-text gap, `16 dp` icon + `label-md`. Variants: **Ready** (`check_circle`, `readyContainer` / `onReadyContainer`), **Needs setup** (`schedule`, `warningContainer` / `onWarningContainer`), **Problem** (`error`, `errorContainer` / `onErrorContainer`). |
| **Banners** | `12 dp` radius, `12–16 dp` padding, `12 dp` gap, leading `20 dp` icon (`18 dp` inside nested cards). **Info:** `surfaceContainer` with `primary` icon. **Warning:** `warningContainer` / `onWarningContainer`. **Error:** `errorContainer` / `onErrorContainer`. |
| **List Card** | `surfaceContainerLow`, `16 dp` radius, clipped rows separated by `1 dp` `outlineVariant` (40% alpha). Each row: `>= 48 dp` height, `16 dp` horizontal / `12 dp` vertical padding, `16 dp` item gap. Gesture rows on Home use `primary` icon when mapped and `onSurfaceVariant` icon when `Not set`. |
| **Switch** | Standard Material 3 switch (`52 × 32 dp` track; checked = `primary` track, `24 dp` `onPrimary` thumb with `16 dp` `check` glyph; unchecked = `surfaceContainerHighest` track, `2 dp` `outline` border, `16 dp` `outline` thumb). |
| **Slider Block** | Inside `surfaceContainerLow` card: header row with `title-md` label and `label-lg` pill badge (`500 ms` / `300 ms`, `tabular-nums`), `body-md` description, `48 dp`-tall slider row (`primary` accent), `label-md` default caption below. |
| **Segmented Tabs (Set up)** | Two-column full-pill container with `1 dp` `outline` border and `1 dp` vertical divider; `>= 48 dp` height; selected segment uses `secondaryContainer` / `onSecondaryContainer` with leading `18 dp` `check` icon. Paired with a `6 dp`-tall rounded progress bar (`surfaceContainerHighest` track, `primary` fill). |
| **Setup Step Cards** | `28 dp` leading circle indicator + `title-md` title + `body-md` one-line text + trailing right-aligned button. **Done:** `readyContainer` check circle, `surfaceContainerLow` card, text button. **Current:** `primary` numbered circle, `primaryContainer` tint + `2 dp` `primary` border, filled primary button. **Waiting:** `surfaceContainerHighest` numbered circle, `surfaceContainerLow` card, no button. **Blocked:** `warning` `priority_high` circle, `warningContainer` card, text button in `onWarningContainer`. |
| **Diagnostics Event Log** | Inside `surfaceContainerLow` card (`16 dp` padding), compact vertical list (`6 dp` row gap), `mono-sm` with `tabular-nums`, 3-column grid: `[timestamp | DOWN/UP | gesture result]`. |
| **Loading Placeholder (Apps)** | `surfaceContainerLow` grouped list card with 4 placeholder rows: `36 dp` circle + pill bar in `surfaceContainerHigh`. |

---

## 8. Voice & Copy Strategy

- **Tone:** Short, plain, honest — sounds like stock Android system settings. Never promotional or chatty.
- **Prohibitions:** No marketing copy, no exclamation marks, no emojis.
- **Capitalisation:** Sentence case across headings, card titles, buttons, chips, and menu items (e.g., `"Short press"`, `"Needs setup"`, `"Reset to defaults"`).
- **Terminology:** Always call the hardware button `"Plus Key"`, the app `"PlusKey Utility"`, and the three gestures `"Short press"`, `"Double press"`, and `"Press and hold"`.
- **Errors & Warnings:** Always state (1) what happened and (2) one concrete fix.

---

## 9. Stitch Screen Inventory & `AGENTS.md` Alignment Notes

All 15 screens/variants inspected in Stitch (`projects/4993661582895526606`):

1. **Home** (`node_7432148359786182710`) + **Status Card — Needs setup** (`node_5834650109992544739`) + **Status Card — Problem** (`node_9719234300236620759`)
2. **Choose action** (`node_3043934394697582913`) + **Open link error** (`node_16831742352155803510`) + **Locked switch (Flashlight)** (`node_9002319270349956660`) + **Empty search** (`node_5339874266823453097`) + **Loading apps** (`node_3651784738757106060`)
3. **Backend** (`node_15671156384782641820`)
4. **Timing** (`node_4684511387787269935`)
5. **Diagnostics** (`node_12204885456329907812`)
6. **Set up** (`node_17906242724288138350`) + **Step 3 blocked** (`node_11666360179352989750`) + **Logcat tab** (`node_3820626565804994821`) + **All done** (`node_9812352486111897000`)

### Where `AGENTS.md` Overrides Stitch Placeholders

When implementing future milestones, keep Stitch's visual tokens above, but enforce these `AGENTS.md` rules where Stitch used generic placeholder content:

- **App name:** Use `"PlusKey Utility"` everywhere (`AGENTS.md` §4), not `"Plus Key"` from the Design System sticker sheet.
- **No accessibility service / no screen-off actions:** Ignore sample copy in Stitch's generic Design System component sheets mentioning `"Accessibility service"` or `"Allow when screen is off"` (`AGENTS.md` §2, §10).
- **Timing slider bounds:** Use `longPressMs` default `500 ms`, range `300..1500 ms` and `doubleWindowMs` default `300 ms`, range `200..600 ms` (`AGENTS.md` §5), rather than Stitch's HTML placeholder attributes (`250..1000` and `150..600`).
- **Action Test button & intent URI preview:** Every action needs a `"Test"` button, and `intent:` URIs show their parsed action/component/package back in the UI (`AGENTS.md` §9).
- **Home overflow menu:** Include `"Follow system theme"` to clear a saved manual Light/Dark override (`AGENTS.md` §11).
- **Status states:** Support all statuses in `AGENTS.md` §5 (`Disabled`, `NeedsSetup`, `Starting`, `Unconfirmed`, `Listening`, `Stopped`, `StopUnconfirmed`, `Error`) and only use the green `ready` chip for `Listening`.
