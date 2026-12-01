# Document Scanner — UI handoff

Everything needed to build the screens in the design canvas. Values here are the literal
ones used in the mockups; `DesignTokens.kt` has them as Compose Multiplatform tokens.

**Contents**

- `index.html` — every screen at real pixel size in one browsable page. Links between
  screens work, so the flow can be clicked through.
- `DesignTokens.kt` — colours, type, spacing, radii, sizes, breakpoints.
- `screens/*.dc.html` — the source of each artboard. Plain HTML with inline styles; open
  one to read exact paddings, sizes and SVG icon paths.
- `screens/canvas.json` — board titles, sizes and positions on the canvas.

The `[APP NAME]`, `[ACCOUNT NAME]` and `[account@example.com]` strings are deliberate
placeholders. Replace them; don't ship them.

---

## 1. Principles the layouts encode

1. **Scanning is the only primary action.** One filled accent button per screen, always
   the scan/continue action, always bottom-anchored on phones.
2. **Private by default, stated plainly.** Every screen that touches the boundary between
   in-app storage and the outside world says what happens, in specific language: what
   leaves, where it goes, what stays. No absolute claims ("zero risk", "we collect
   nothing") — the wording is about *this* behaviour, not about guarantees.
3. **One accent colour.** Warning and error tones are status only; they are never used
   for an action a user is meant to take.
4. **Nothing smaller than 44 dp.** Including the segmented controls and the corner
   handles (20 dp visual dot inside a 44 dp target).
5. **No fake chrome.** No painted status bar, no painted home indicator, no fake
   keyboard. The mockups leave 56 px at the top of phone frames as safe-area padding;
   use real insets.

---

## 2. Navigation

```
Library ──► Capture ──► Adjust corners ──► Adjust appearance ──► Saved document ──► Export/share
   │           │              ▲
   │           └─ gallery icon ─► system photo picker ─┘
   └──► Settings
```

- Capture, corner adjustment and appearance adjustment are one task stack. Backing out of
  the stack with captured pages should ask before discarding.
- The gallery icon opens the platform picker (`PhotoPicker` on Android,
  `PHPickerViewController` on iOS). The chosen image re-enters the flow at **Adjust
  corners** — never straight into the library.
- On Adjust corners the secondary button is source-dependent:
  camera → **Retake photo**, gallery → **Choose another photo**. Primary is always
  **Apply scan**.
- Tablets replace back-navigation between Library and Document with a two-pane layout;
  the editor stays a full-window modal task.

---

## 3. Screens

### 3.1 Library — `Library.dc.html`, `LibraryList.dc.html`, `LibraryEmpty.dc.html`

Top: title *Documents* (serif 34), privacy line *“Scan offline. Stored privately on this
device.”* with a lock glyph, settings icon button 44×44.

Search field 46 dp, then a meta row (*“4 documents · Newest first”*) with the grid/list
toggle — two 44×44 buttons in a 13 dp-radius container, `aria-pressed` equivalent is
`Modifier.semantics { selected = … }`.

- **Grid**: 2 columns on phone, 12 dp gap; card = 10 dp padding, 132 dp thumbnail,
  name (15/Medium), meta (12) `"3 pages · Today"`.
- **List**: 58×72 thumbnail, name, meta, chevron; search matches highlight with
  `accentSoft` behind the matched run. Search covers **document names only** — say so
  in the empty-results hint.
- **Empty**: line illustration, *“Your first scan starts here”*, one sentence on how to
  start, and the privacy note in a `sunken` block. Button label changes to
  *“Scan your first document”*.

Bottom, in order: primary **Scan document** (56 dp) → 16 dp → 1 px rule → 14 dp → ad
banner (56 dp). The rule and the 16 dp gap exist so a mis-tap on the ad cannot reach the
scan button; keep both.

**Ad rules.** This is the only ad in the app. Reserve its height while the library loads
so nothing shifts under the thumb. Label it. Tablet uses a 728×90 slot, 74 dp tall, at
the bottom of the document column — not in the side nav or the preview pane.
*Open question for you:* the mockup keeps the ad on the first-run empty state because the
spec says "bottom of the library". Suppressing it until the first document exists is a
one-line change and a kinder first run.

### 3.2 Capture — `Capture.dc.html`

Dark shell in both themes. Top bar: close, *Scan document*, flash control (cycles
Off/On/Auto, label visible next to the glyph).

Viewport is a rounded 22 dp well. Edge detection draws a 2 px `guide` outline with 10%
fill and four 22 px corner brackets; a pill at the top reads *Edges detected* with a
filled dot. Hint under the page: *“Hold steady — capturing automatically”* in auto mode,
*“Tap the button to capture”* in manual.

Mode row: Automatic / Manual, 44 dp tall.

Capture bar: gallery button 56 (left), shutter 78 with 4 px ring (centre), review
thumbnail 56 with page-count badge (right). Under it: *“2 pages captured · Review”*.
The review thumbnail and the Review link go to the same place. Both are hidden at zero
pages.

### 3.3 Adjust corners — `Corners.dc.html`

Photo shown large with a 2 px quad outline, rule-of-thirds guides, and four draggable
handles. Each handle is a 44 dp target containing a 20 dp dot with a 3 px shell-coloured
ring. A 96 dp circular loupe follows the active handle, offset so the finger doesn't
cover it — show it only while dragging.

Handles must also be keyboard/switch operable: arrow keys nudge by 1 px, with a longer
step on modifier. Hint: *“Drag the four corners to the edges of the page.”*

Actions: **Apply scan** (accent) then the source-dependent secondary. Applying runs
perspective correction + enhancement and lands on Adjust appearance.

### 3.4 Adjust appearance — `Adjust.dc.html`, `AdjustDark.dc.html`

Pager row *Page 2 of 3* with prev/next; page preview in a `sunken` well.

Tool row: Crop / Rotate / Brightness / Contrast — 62 dp tall, icon over label, one
selected at a time and filled with the accent. **Only the selected tool's secondary
control is shown** (the mockup shows Brightness selected with its slider card). Crop and
Rotate take over the preview instead of adding a control card.

Filter row with real previews: Original, Colour, Grayscale, Black & White. The selected
one gets a 2 px accent ring and an accent label — don't rely on the ring alone, keep the
label weight change too.

Primary: **Apply to page 2 & continue**. On tablet the panel adds *Apply to all 3 pages*.

### 3.5 Saved document — `Document.dc.html`, `DocumentDark.dc.html`

Editable name is a real text field styled as the serif title with a rule underneath and a
pencil affordance; committing on blur or IME-done. Meta line: *“3 pages · Scanned today ·
Stays in the app.”* Top-centre chip: *Saved privately*.

Page rail: 62×80 thumbnails with number badges, selected gets a 2 px accent border, plus a
dashed **Add** tile that returns to Capture. Long-press starts reorder; the dragging state
is in `Components.dc.html`.

Row of three secondary actions — Edit page / Reorder / Select. Delete lives inside Select
mode (and in the tablet panel, where there's room). Footnote: *“Original photos are kept,
so you can revise crops and filters later.”* — this is a promise about storage: keep the
source image alongside the processed one.

Primary: **Export or share**.

### 3.6 Export or share — `Export.dc.html`, `ExportDark.dc.html`

Filename field with a live suffix (`.pdf` / `.jpg`) that follows the format choice.
Format: two selectable cards, PDF (*“One file, all 3 pages”*) and JPEG (*“3 images”*).
Quality: Small / Standard / High segmented, 48 dp.

Summary row: page count, format, *estimated* size — only render the size once it's
computed; drop the phrase rather than showing a spinner inline.

Explanation, verbatim intent: *“Exporting saves a copy outside the app, where other apps
can reach it. The original stays in your private library.”*

Two actions: **Save to device** (platform save-location picker / document picker) and
**Share** (Android `Intent.ACTION_SEND`, iOS `UIActivityViewController`). No Drive button
anywhere on this screen — Drive is global, in Settings.

### 3.7 Settings — `Settings.dc.html` (off), `SettingsDark.dc.html` (connected + syncing), `StateSyncError.dc.html` (offline)

Sections: Appearance (System/Light/Dark segmented) · Export (default quality row) ·
Google Drive sync · About.

Drive section, disconnected: cloud glyph, *“No account connected”*, *“The app works fully
offline without it.”*, **Connect Google account**, and the note *“With sync off, scans stay
inside the app. They don't appear in your Gallery or Files until you export or share them.”*

Connected: account row with avatar, name, email and **Disconnect**; **Sync document
library** switch (off by default) with subtitle *“Copies existing and new scans to
Drive”*; **Sync on Wi-Fi only** switch; status block; **Sync now** and **Pause**.

Status block states — all five are drawn in `Components.dc.html`:

| State | Copy | Treatment |
|---|---|---|
| Off | Sync off · documents stay on this device | `sunken` |
| Syncing | Syncing 2 of 4 documents + progress + last successful sync | `accentSoft` |
| Synced | All documents synced · today, 09:12 | `accentSoft`, check glyph |
| Paused | Paused · waiting for Wi-Fi | `sunken`, pause glyph |
| Error | Couldn't reach Drive · Try again | `errorSurface` + `errorLine`, retry + “What failed?” |

Offline also shows a quiet banner at the top of Settings: *“You're offline. Scanning still
works.”*

Persistent footer notice: *“Documents live only in the app. Export or sync anything
important before you uninstall [APP NAME].”*

### 3.8 Consent before sync — `StateSyncConsent.dc.html`

Required step: turning the sync switch on opens this sheet; the switch only moves after
**Turn on sync**. Three points, in this order and with these emphases:

1. *Your existing documents **and every new scan** are copied to your Google Drive.*
2. *Local documents stay hidden from your Gallery and Files.*
3. *The synced copies live in your Drive account, where Google's terms and your Drive
   sharing settings apply.* (warning-toned glyph)

Footer: *“You can turn sync off at any time. Copies already in Drive stay there until you
remove them.”* Buttons: **Turn on sync** / **Not now**.

### 3.9 Other states

- `StatePermission.dc.html` — camera denied. Explain, then **Open device settings** and
  **Import a photo instead**. Note that camera frames are processed on-device.
- `StateProcessing.dc.html` — applying scan. Determinate progress when page count is
  known, page counter, cancellable.
- `StateLibraryLoading.dc.html` — skeleton grid, one status line, ad space reserved.

---

## 4. Tablet

`TabletLibrary` · `TabletDocument` · `TabletEditor` · `TabletPortrait`.

- **Side nav 248 dp**, persistent at Expanded: wordmark, the **Scan document** primary,
  Documents / Settings, and the privacy note pinned to the bottom.
- **Library (expanded)**: nav + 3-column grid + 340 dp preview pane showing the selected
  document with its page rail and the export action. Selecting in the grid updates the
  pane; it does not navigate.
- **Document (expanded)**: nav + 104 dp vertical page rail + large page + 272 dp actions
  panel. Export moves up into the header row.
- **Editor**: full-window modal, no side nav. Page canvas left with zoom control, 378 dp
  tools panel right, *Apply to all pages* switch pinned to the panel bottom.
- **Portrait (medium)**: nav + wider grid, no preview pane — selecting navigates. Shown
  in dark to check both themes at tablet size.

Same component set, same labels, both orientations. Don't introduce tablet-only wording.

---

## 5. Accessibility

- Contrast: body text ≥ 4.5:1 on its own background in both themes; `inkMuted` and
  `inkFaint` were darkened/lightened to meet it. Re-check if you retint anything.
- Every icon-only control needs a content description — the mockups carry `aria-label`
  on each one; the text is a reasonable starting string.
- Selected states carry a label or weight change in addition to colour (filters, tools,
  segmented controls).
- Corner handles, sliders and the page rail need keyboard/switch alternatives.
- Status changes (syncing, applying scan, library loading) should be announced politely,
  not assertively.

---

## 6. Assets

No bitmaps. Every glyph in the designs is an inline stroke SVG at 1.7 px, round caps —
lift the paths straight out of any `screens/*.dc.html`, or match them to an icon set
(they're drawn to the Lucide geometry your wireframes used). Document thumbnails in the
mockups are drawn rules standing in for a real page render.
