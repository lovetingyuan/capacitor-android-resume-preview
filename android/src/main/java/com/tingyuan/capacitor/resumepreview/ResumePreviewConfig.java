package com.tingyuan.capacitor.resumepreview;

import androidx.annotation.Nullable;
import com.getcapacitor.PluginConfig;

/** Immutable runtime configuration parsed from capacitor.config (plugins.ResumePreview). */
final class ResumePreviewConfig {
    static final boolean DEFAULT_ENABLED = true;
    static final int DEFAULT_MIN_BACKGROUND_MS = 5_000;
    static final int DEFAULT_MAX_VISIBLE_MS = 2_500;
    static final int DEFAULT_MAX_DRAW_WAIT_MS = 250;
    static final int DEFAULT_FADE_DURATION_MS = 120;
    static final int DEFAULT_MAX_EDGE = 960;
    static final int DEFAULT_COMMIT_FRAMES = 3;
    static final boolean DEFAULT_OFFSCREEN_PRE_RASTER = true;
    static final boolean DEFAULT_BLOCK_TOUCH_DURING_PREVIEW = true;

    private static final int MIN_MAX_VISIBLE_MS = 200;
    private static final int MAX_MAX_VISIBLE_MS = 15_000;
    private static final int MAX_MIN_BACKGROUND_MS = 3_600_000;
    private static final int MAX_DRAW_WAIT_LIMIT_MS = 2_000;
    private static final int MAX_FADE_DURATION_MS = 1_000;
    private static final int MIN_MAX_EDGE = 240;
    private static final int MAX_MAX_EDGE = 2_400;
    private static final int MAX_COMMIT_FRAMES = 10;

    final boolean enabled;
    final int minBackgroundMs;
    final int maxVisibleMs;
    final int maxDrawWaitMs;
    final int fadeDurationMs;
    final int maxEdge;
    final int commitFrames;
    final boolean offscreenPreRaster;
    final boolean blockTouchDuringPreview;

    ResumePreviewConfig(
        boolean enabled,
        int minBackgroundMs,
        int maxVisibleMs,
        int maxDrawWaitMs,
        int fadeDurationMs,
        int maxEdge,
        int commitFrames,
        boolean offscreenPreRaster,
        boolean blockTouchDuringPreview
    ) {
        this.enabled = enabled;
        this.minBackgroundMs = clamp(minBackgroundMs, 0, MAX_MIN_BACKGROUND_MS);
        this.maxVisibleMs = clamp(maxVisibleMs, MIN_MAX_VISIBLE_MS, MAX_MAX_VISIBLE_MS);
        this.maxDrawWaitMs = clamp(maxDrawWaitMs, 0, MAX_DRAW_WAIT_LIMIT_MS);
        this.fadeDurationMs = clamp(fadeDurationMs, 0, MAX_FADE_DURATION_MS);
        this.maxEdge = clamp(maxEdge, MIN_MAX_EDGE, MAX_MAX_EDGE);
        this.commitFrames = clamp(commitFrames, 0, MAX_COMMIT_FRAMES);
        this.offscreenPreRaster = offscreenPreRaster;
        this.blockTouchDuringPreview = blockTouchDuringPreview;
    }

    static ResumePreviewConfig from(@Nullable PluginConfig config) {
        if (config == null) {
            return new ResumePreviewConfig(
                DEFAULT_ENABLED,
                DEFAULT_MIN_BACKGROUND_MS,
                DEFAULT_MAX_VISIBLE_MS,
                DEFAULT_MAX_DRAW_WAIT_MS,
                DEFAULT_FADE_DURATION_MS,
                DEFAULT_MAX_EDGE,
                DEFAULT_COMMIT_FRAMES,
                DEFAULT_OFFSCREEN_PRE_RASTER,
                DEFAULT_BLOCK_TOUCH_DURING_PREVIEW
            );
        }
        return new ResumePreviewConfig(
            config.getBoolean("enabled", DEFAULT_ENABLED),
            config.getInt("minBackgroundMs", DEFAULT_MIN_BACKGROUND_MS),
            config.getInt("maxVisibleMs", DEFAULT_MAX_VISIBLE_MS),
            config.getInt("maxDrawWaitMs", DEFAULT_MAX_DRAW_WAIT_MS),
            config.getInt("fadeDurationMs", DEFAULT_FADE_DURATION_MS),
            config.getInt("maxEdge", DEFAULT_MAX_EDGE),
            config.getInt("commitFrames", DEFAULT_COMMIT_FRAMES),
            config.getBoolean("offscreenPreRaster", DEFAULT_OFFSCREEN_PRE_RASTER),
            config.getBoolean("blockTouchDuringPreview", DEFAULT_BLOCK_TOUCH_DURING_PREVIEW)
        );
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
