# Extension & theme store

This folder is the single source of truth for MultiVPN's extension (core)
catalogue and JSON theme marketplace. The Android app reads exactly these files:

- `store/index.json` — list of extensions and paths to their descriptors.
- `store/extensions/<id>.json` — one descriptor per extension (download URL,
  archive format, binary name, version, architecture).
- `store/themes/index.json` — list of themes (`id`, `name`, `density`, `file`).
- `store/themes/<id>.json` — a complete, validated JSON theme document.
- Starter presets: `compact-pro-dark.json`, `minimal-light.json`,
  `cyber-glass.json`.

## How updates are picked up

1. **Bundled copy:** `app/build.gradle` runs the `syncStoreAssets` task on every
   build. It copies the whole `store/` folder (including `store/themes/`) into
   generated assets, so any change pushed here is automatically included in the
   next APK.
2. **Remote sync:** on launch (and when tapping **Refresh / Sync**) the app
   downloads `store/index.json` plus the referenced extension descriptors, and
   `store/themes/index.json` plus the referenced theme files, from `main` on
   GitHub. Changed files are copied into the app's private
   `extension_store/` / `theme_store/` caches. Installed core extensions whose
   version differs show an **Update** button.
3. **Validation:** `scripts/validate_store.py` validates the folder locally and
   in the **Extension Store Sync** GitHub Actions workflow on every push that
   touches `store/`.

## Adding or updating an extension

1. Add/edit `store/extensions/<id>.json`.
2. Add the entry (`id`, `name`, `version`, `file`) to `store/index.json`.
3. Run `python3 scripts/validate_store.py`.
4. Commit and push — the next CI build bundles the updated store, and existing
   app installs pick it up on the next store refresh.

Descriptor fields: `id`, `name`, `description`, `downloadUrl`, `fileName`,
`archive`, `archiveFormat` (`tar.gz`, `zip`, `gz`), `binaryName`, `version`,
`architecture`, optional `sha256`.

## JSON theme schema

Themes live in `store/themes/`. The app scans this folder automatically (bundled
assets, remote cache, and user-imported custom themes). Every theme file has
five required top-level sections:

- `meta` — `id`, `name`, optional `author`, `version`, `description`.
- `density` — `scale` (`compact` / `standard` / `comfortable`) and CSS
  dimensions `buttonHeight` (32–44px), `connectButtonSize` (48–72px),
  `cardPadding` (8–24px), `elementGap` (4–20px), `fontSizeBase` (12–16px),
  `fontSizeMono` (10–14px).
- `colors` — strict `#RRGGBB` values: `bgPrimary`, `bgSecondary`, `bgCard`,
  `bgHover`, `textPrimary`, `textSecondary`, `accentPrimary`, `accentText`,
  `statusConnected`, `statusConnecting`, `statusError`, `border`.
- `shapeAndEffects` — `borderRadiusCard` (0–28px), `borderRadiusButton`
  (0–24px), `borderWidth` (0–4px), `cardBlur` (0–24px; set `"0px"` to disable
  backdrop blur for mobile GPU performance), plus safe CSS strings `shadow`,
  `fontFamilyUI`, `fontFamilyMono`.
- `layoutOverrides` — `connectButtonPosition` (`top-bar` / `bottom` /
  `floating`), booleans `showSpeedGraph`, `compactServerList`,
  `sidebarCollapsed`.

`ThemeManager` validates the JSON, applies defaults/clamping, maps colours and
density tokens to Material 3 (`ColorScheme`, `Shapes`, `Typography`, card/button
sizing), sets the Android system bar colour from `colors.bgPrimary`, and
generates matching CSS `:root` variables plus `<meta name="theme-color">` for
the HTML bridge (`filesDir/theme_bridge/current-theme.html`).

Theme actions in the app: **Apply**, **Export JSON** (copies canonical JSON to
the clipboard), **Import theme** (from clipboard or file), and **Material You**
to return to dynamic system colours.

## Adding or updating a theme

1. Add/edit `store/themes/<id>.json` following the schema above.
2. Add/update its entry in `store/themes/index.json`.
3. Run `python3 scripts/validate_store.py`.
4. Commit and push.
