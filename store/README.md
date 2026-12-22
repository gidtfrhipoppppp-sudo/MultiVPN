# Extension store

This folder is the single source of truth for MultiVPN's extension (core)
catalogue. The Android app reads exactly these files:

- `store/index.json` — list of extensions and paths to their descriptors.
- `store/extensions/<id>.json` — one descriptor per extension (download URL,
  archive format, binary name, version, architecture).

## How updates are picked up

1. **Bundled copy:** `app/build.gradle` runs the `syncStoreAssets` task on every
   build. It copies `store/` into the generated assets folder, so any change
   pushed to this folder is automatically included in the next APK.
2. **Remote sync:** on launch (and when tapping **Refresh**) the app downloads
   `store/index.json` and every file it references from `main` on GitHub,
   compares them with its local cache and automatically copies changed files
   into the app's private `extension_store/` cache. The store list updates
   immediately, and installed extensions whose version differs show an
   **Update** button.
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
