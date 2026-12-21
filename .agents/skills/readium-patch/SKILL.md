---
name: readium-patch
description: >-
  Safely modifies or troubleshoots the vendored readium-kit composite build in EBookReader without regressing custom text selection, anti-black-screen pagination, or theme/writing-mode overrides.
  Use this skill before editing any file under readium-kit/ or debugging EPUB selection, pagination, black screens, or CSS/theme rendering.
---

# Vendored Readium Patch SOP

## 1. Mandatory Pre-Read
Before editing `readium-kit/`, read `docs/readium-patches.md` in full to review all 9 patched files and their invariants.

## 2. Decide Patch Location First
- Prefer solving app-level behavior in `app/src/main/java/com/ebookreader/ui/reader/` whenever possible.
- Only edit `readium-kit/` when WebView, JS bridge, CSS injection, or `ReflowableResource` internals require it.
- Never waste searches inside `readium-kit/demos/`, `readium-kit/test-app/`, or `readium-kit/docs/`.

## 3. Non-Negotiable Invariants
- **Selection coordinate contract**: `selectAtPoint` takes WebView-local dp coordinates (no padding); `extendStart`/`extendEnd` take outer `Box` dp coordinates; returned `DpRect` values must divide by `document.body.currentCSSZoom` before adding `paddingShift`.
- **Native selection double lock**: keep both `disableSelection = true` (`ReadiumCssInjector`) and `startActionMode() = null` (`RelaxedWebView`).
- **Anti-black-screen pair**: keep eager `WebViewScrollController` creation in `onCreated` paired with the `documentSized` gate + `maxScrollX/Y > 0` polling and `go()` 5s timeout.
- **Compositor-only redraw**: force redraw with `translateZ(0)` only; never toggle `display: none`.
- **Theme & writing-mode CSS**: keep `html, body { background-color: transparent !important; }`, the post-`afterCss` `:root, :root *` writing-mode rule, `ReadiumCssApi.escapeJsString()`, and `WebViewServer` HTML `Cache-Control: no-store`.

## 4. Verification & Ledger Sync
1. Run `.\gradlew.bat :app:assembleDebug --console=plain` (composite build must compile cleanly).
2. Update `docs/readium-patches.md` with the file path, root cause, and new invariant.
3. On a device, smoke-test **both** paginated (左右翻页) and scrolled (上下滚动) modes: long-press selection + handle drag, theme switch (Default/Sepia/Dark), font resize position restore, and reopening a mid-book chapter.
