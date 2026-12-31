declare module "@capacitor/cli" {
  interface PluginsConfig {
    /**
     * Configuration for the Android WebView resume preview plugin.
     * All options are optional; the plugin works out of the box with zero configuration.
     */
    ResumePreview?: ResumePreviewConfig;
  }
}

export interface ResumePreviewConfig {
  /**
   * Whether the resume preview is enabled at startup.
   *
   * Set to `false` if your app starts on an authentication or sensitive screen and
   * you want to opt in via `ResumePreview.setEnabled({ enabled: true })`.
   *
   * @default true
   */
  enabled?: boolean;

  /**
   * Minimum background duration in milliseconds before showing the resume preview.
   *
   * Quick switches shorter than this threshold skip the overlay unless Android
   * dispatched a background memory-trim signal (`onTrimMemory`) while stopped.
   *
   * @default 5000
   */
  minBackgroundMs?: number;

  /**
   * Maximum time in milliseconds the snapshot overlay may stay visible before
   * being forcibly dismissed as a safety guard.
   *
   * On healthy resumes the overlay is dismissed as soon as the WebView finishes
   * painting, typically well below this limit.
   *
   * @default 2500
   */
  maxVisibleMs?: number;

  /**
   * Maximum time in milliseconds to briefly hold the first draw when no matching
   * snapshot bitmap is available (for example, on a disabled screen or after a
   * screen size change). Set to `0` to disable fallback draw-holding.
   *
   * @default 250
   */
  maxDrawWaitMs?: number;

  /**
   * Fade-out duration in milliseconds once the WebView has committed real frames.
   * Set to `0` to remove the overlay immediately without animation.
   *
   * @default 120
   */
  fadeDurationMs?: number;

  /**
   * Maximum pixel length of the snapshot's longest edge. Also capped at `0.5x`
   * of the WebView's size and stored in compact `RGB_565` format in memory only.
   *
   * @default 960
   */
  maxEdge?: number;

  /**
   * Number of Android hardware frame commits to wait after `VisualStateCallback`
   * before starting the reveal transition.
   *
   * @default 3
   */
  commitFrames?: number;

  /**
   * Temporarily enable `WebSettings.setOffscreenPreRaster(true)` while recovering
   * from the background, then restore the original setting once revealed.
   *
   * @default true
   */
  offscreenPreRaster?: boolean;

  /**
   * Consume taps on the static preview until the live WebView is ready.
   * Touch input is restored immediately as soon as the fade-out begins.
   * System back navigation is never blocked.
   *
   * @default true
   */
  blockTouchDuringPreview?: boolean;
}

export interface SetEnabledOptions {
  /**
   * Whether the plugin may capture and display an in-memory resume snapshot.
   */
  enabled: boolean;

  /**
   * When `true`, immediately clears any cached snapshot and active overlay even
   * if `enabled` remains `true` (for example, when switching user accounts).
   *
   * @default false
   */
  reset?: boolean;
}

export interface CaptureResult {
  /**
   * `true` when an in-memory snapshot is ready (either newly captured or already cached).
   */
  captured: boolean;
}

export interface ResumePreviewState {
  /**
   * `true` on Android API 26+, `false` on Web, iOS, or unsupported Android versions.
   */
  supported: boolean;

  /**
   * Current enabled state of the resume preview.
   */
  enabled: boolean;

  /**
   * Whether an in-memory snapshot bitmap is currently cached.
   */
  hasSnapshot: boolean;

  /**
   * Whether the preview overlay or fallback draw hold is currently active.
   */
  showing: boolean;
}

export interface ResumePreviewPlugin {
  /**
   * Enable or disable the in-memory resume preview.
   *
   * Disabling immediately discards any cached snapshot and active overlay.
   * Safe no-op on Web and iOS.
   */
  setEnabled(options: SetEnabledOptions): Promise<void>;

  /**
   * Immediately discard any cached snapshot and dismiss any active overlay.
   *
   * Call when switching in-app themes dynamically (independent of OS dark mode),
   * switching accounts, or leaving sensitive content.
   * Safe no-op on Web and iOS.
   */
  invalidate(): Promise<void>;

  /**
   * Proactively capture a snapshot of the current WebView surface while it is
   * still active and visible.
   *
   * Useful right before calling `App.minimizeApp()` so the snapshot is guaranteed
   * to complete before the Activity moves to the back.
   * Safe no-op returning `{ captured: false }` on Web and iOS.
   */
  capture(): Promise<CaptureResult>;

  /**
   * Return the current runtime state of the resume preview plugin.
   */
  getState(): Promise<ResumePreviewState>;
}
