# capacitor-android-resume-preview

[简体中文](./README.zh-CN.md)

Eliminate the brief white/blank screen flash when resuming a Capacitor Android app from the background—especially on low-end devices or after staying in the background for a minute or longer.

**Zero configuration by default.** Install the package and run `npx cap sync android`; no `MainActivity` edits and no JavaScript imports are required unless you want to customize privacy boundaries or timing.

## Why This Happens

On Android, an app's WebView page state and its GPU drawing resources can be reclaimed independently:

1. After ~10 seconds hidden, Chromium `AwContents` reclaims its hardware draw functor (`AwDrawFn`).
2. Under background memory pressure or after ~1 minute in the background (`TRIM_MEMORY_BACKGROUND`), Chromium's `AwContents::TrimMemory` evicts WebView tile memory and GPU textures, while Android's Cached Apps Freezer / zram may freeze or swap out the sandboxed renderer process.
3. When the user switches back, the Activity window becomes visible immediately, while the WebView takes several frames—or hundreds of milliseconds on low-end devices—to unfreeze the renderer, recreate the draw functor, and re-rasterize tiles. During that gap, the window shows only the flat background color (a harsh white flash in light mode).

## How the Plugin Fixes It

1. **Compact in-memory snapshot on leave**: Captures a scaled `PixelCopy` snapshot of the WebView on window focus loss and `onPause()`, compacts it into `RGB_565` (~550–830 KB on typical phones, never written to disk), and keeps it alive across `onTrimMemory(TRIM_MEMORY_BACKGROUND)`—the exact signal that evicts Chromium's tiles.
2. **Seamless first-frame coverage**: On `onRestart()` (before the window becomes visible), overlays the snapshot with `alpha = 0.995f` so Android HWUI does **not** occlusion-cull `WebView.onDraw()` underneath, while temporarily enabling `WebSettings.setOffscreenPreRaster(true)` to accelerate tile rasterization.
3. **Multi-stage paint readiness barrier**: Instead of dismissing on a fixed timer or a premature `VisualStateCallback`, waits for:
   - The window to become `VISIBLE` and execute its first visible `onDraw()` (recreating the hardware draw functor and restoring tile memory),
   - Two visible `requestAnimationFrame` ticks inside the WebView (automatically via Capacitor's bridge—no JS listener required—proving the renderer is unfrozen and post-visibility updates ran),
   - `WebView.postVisualStateCallback()`,
   - 3 hardware frame commits (`registerFrameCommitCallback` on API 29+, `postOnAnimation` on API 26–28).
4. **Immediate touch handoff & clean teardown**: Unblocks taps the instant reveal starts, fades out smoothly over `120ms`, recycles/releases memory, and restores `offscreenPreRaster`. Always guarded by a configurable timeout (`2500ms`) and safe across lock-screen wakes, orientation changes, and OS dark-mode switches.

## Requirements

- Capacitor `>= 8.0.0` (tested with Capacitor 9)
- Android API `26+` (Android 8.0+) for `PixelCopy` window capture; degrades safely on older API levels
- Web and iOS are supported via safe no-op stubs (no platform checks needed in app code)

## Install (Zero-Config)

```bash
npm install capacitor-android-resume-preview
npx cap sync android
```

That's it. Capacitor automatically discovers and loads `ResumePreviewPlugin` on Android—no `MainActivity.java` changes and no JS initialization code are needed.

## Optional Configuration (`capacitor.config.ts`)

All options are optional:

```ts
import type { CapacitorConfig } from '@capacitor/cli';
import 'capacitor-android-resume-preview';

const config: CapacitorConfig = {
  appId: 'com.example.app',
  appName: 'MyApp',
  webDir: 'dist',
  plugins: {
    ResumePreview: {
      enabled: true,
      minBackgroundMs: 5000,
      maxVisibleMs: 2500,
      maxDrawWaitMs: 250,
      fadeDurationMs: 120,
      maxEdge: 960,
      commitFrames: 3,
      offscreenPreRaster: true,
      blockTouchDuringPreview: true,
    },
  },
};

export default config;
```

| Option | Type | Default | Description |
| --- | --- | --- | --- |
| `enabled` | `boolean` | `true` | Enable at startup. Set to `false` if your app boots on a login/sensitive screen and wants to opt in later via `setEnabled()`. |
| `minBackgroundMs` | `number` | `5000` | Minimum background duration (ms) before showing the preview. Ignored (preview still shown) when Android sends a background `onTrimMemory` signal. |
| `maxVisibleMs` | `number` | `2500` | Safety timeout (ms) before forcing overlay dismissal. |
| `maxDrawWaitMs` | `number` | `250` | Brief first-draw hold (ms) used only when no matching snapshot is available. Set `0` to disable. |
| `fadeDurationMs` | `number` | `120` | Fade-out duration (ms) once real frames are committed. Set `0` for instant removal. |
| `maxEdge` | `number` | `960` | Longest edge cap in pixels (also capped at `0.5x` view size; stored as `RGB_565`). |
| `commitFrames` | `number` | `3` | Hardware frame commits to wait after `VisualStateCallback` before revealing. |
| `offscreenPreRaster` | `boolean` | `true` | Temporarily enable `WebSettings.setOffscreenPreRaster(true)` while resuming (never overrides if already enabled by the host app). |
| `blockTouchDuringPreview` | `boolean` | `true` | Absorb taps on the static snapshot until reveal starts. System Back is never blocked. |

## Extra APIs (For Cases Zero-Config Cannot Know)

Because the plugin cannot know your app's routing, authentication state, in-app theme toggle, or programmatic minimize calls, it exposes four lightweight cross-platform methods (safe no-ops on Web & iOS):

### 1. Exclude Sensitive Pages / Dialogs & Account Switches

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

// Disable on login, payment, or sensitive modals (immediately clears any cached snapshot)
await ResumePreview.setEnabled({ enabled: false });

// Re-enable on regular pages
await ResumePreview.setEnabled({ enabled: true });

// Switching accounts while staying enabled: clear any previous user's snapshot immediately
await ResumePreview.setEnabled({ enabled: true, reset: true });
```

### 2. Invalidate After Manual In-App Theme Changes

The plugin automatically invalidates snapshots when the Android system `uiMode` (OS dark/light mode) changes. If your app has an **in-app theme toggle** independent of the OS setting, call `invalidate()` when the theme changes:

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

await ResumePreview.invalidate();
```

### 3. Capture Before `App.minimizeApp()`

When minimizing programmatically (e.g. pressing Back on the root screen via `@capacitor/app`), calling `capture()` right before `App.minimizeApp()` guarantees the snapshot completes while the window surface is still frontmost:

```ts
import { App } from '@capacitor/app';
import { ResumePreview } from 'capacitor-android-resume-preview';

await ResumePreview.capture();
await App.minimizeApp();
```

### 4. Inspect Runtime State

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

const state = await ResumePreview.getState();
// { supported: true, enabled: true, hasSnapshot: false, showing: false }
```

### Optional Native `MainActivity` Helpers (Advanced)

Capacitor's `Plugin` base class does not forward `Activity.onUserLeaveHint()` or `Activity.moveTaskToBack(boolean)`. For almost all apps, the plugin's built-in `OnWindowFocusChangeListener` + `handleOnPause()` (plus JS `await ResumePreview.capture()` before `App.minimizeApp()`) is already sufficient.

If you already maintain a custom `MainActivity.java` and want extra-early native hooks or native theme invalidation, you can optionally call the static helpers:

```java
import com.tingyuan.capacitor.resumepreview.ResumePreviewPlugin;

@Override
protected void onUserLeaveHint() {
    ResumePreviewPlugin.capture(getBridge());
    super.onUserLeaveHint();
}

@Override
public boolean moveTaskToBack(boolean nonRoot) {
    ResumePreviewPlugin.capture(getBridge());
    return super.moveTaskToBack(nonRoot);
}

// Inside your custom native theme switcher when background color changes:
ResumePreviewPlugin.invalidate(getBridge());
```

## Privacy & Trade-offs

- **RAM only, never disk**: Snapshots live solely in process memory (`~550–830 KB` `RGB_565`) and are discarded as soon as the live WebView finishes revealing or when the user returns quickly.
- **`FLAG_SECURE` respected**: Capture is automatically skipped if the window has `WindowManager.LayoutParams.FLAG_SECURE`.
- **Background state changes**: If your app updates UI in the background (for example, advancing to the next song in a music player), the user may briefly see the previous frame for ~100ms–few hundred ms before smoothly fading to the updated live screen.
- **Process death / cold restart**: This plugin solves warm-resume blank flashes when the Activity & page state are still alive. Cold starts after Android kills the app process continue to go through your normal SplashScreen flow.

## Development & Verification

```bash
npm install
npm run verify:web      # lint + typecheck + build + JS tests
npm run verify:android  # Gradle assembleDebug + assembleRelease + JUnit tests
npm run pack:check      # inspect published npm tarball contents
```

## License

[MIT](./LICENSE)
