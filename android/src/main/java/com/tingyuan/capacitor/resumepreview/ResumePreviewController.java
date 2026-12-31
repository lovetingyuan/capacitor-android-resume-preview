package com.tingyuan.capacitor.resumepreview;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.webkit.WebView;
import android.widget.ImageView;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages a compact in-memory snapshot of the WebView across background transitions
 * and keeps it over the WebView until the renderer and hardware pipeline commit real frames.
 */
final class ResumePreviewController {
    interface PaintRequester {
        boolean requestResumePaint(int token);
    }

    interface CaptureCallback {
        void onComplete(boolean captured);
    }

    // Slightly below 1.0f prevents HWUI occlusion culling from skipping WebView.onDraw().
    private static final float OVERLAY_ALPHA = 0.995f;

    private final Window window;
    private final WebView view;
    private final ResumePreviewConfig config;
    private final PaintRequester paintRequester;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishResume(true);
    private final ViewTreeObserver.OnPreDrawListener holdDraw = () -> false;
    private final List<CaptureCallback> pendingCaptureCallbacks = new ArrayList<>();
    private final ViewTreeObserver.OnDrawListener firstVisibleDrawListener = new ViewTreeObserver.OnDrawListener() {
        @Override
        public void onDraw() {
            if (!awaitingFirstDraw || view.getWindowVisibility() != View.VISIBLE) {
                return;
            }
            awaitingFirstDraw = false;
            int token = showToken;
            mainHandler.post(() -> {
                removeFirstDrawListener();
                if (token != showToken || overlay == null) {
                    return;
                }
                startReadinessBarrier(token);
            });
        }
    };

    private boolean enabled;
    private long captureGeneration;
    private boolean capturing;
    private Bitmap bitmap;
    private int width;
    private int height;
    private int capturedOrientation;

    private int showToken;
    private boolean holdingDraw;
    private boolean awaitingFirstDraw;
    private boolean awaitingPaintConfirm;
    private boolean revealing;
    private boolean offscreenPreRasterForced;
    private ImageView overlay;

    ResumePreviewController(
        Window window,
        WebView view,
        ResumePreviewConfig config,
        @Nullable PaintRequester paintRequester
    ) {
        this.window = window;
        this.view = view;
        this.config = config;
        this.paintRequester = paintRequester;
        this.enabled = config.enabled;
    }

    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean hasSnapshot() {
        return bitmap != null && !bitmap.isRecycled();
    }

    boolean isShowing() {
        return overlay != null || holdingDraw;
    }

    void setEnabled(boolean enabled, boolean reset) {
        this.enabled = enabled;
        if (!enabled || reset) {
            clear();
        } else if (!isShowing()) {
            discardCapture();
        }
    }

    void capture(@Nullable CaptureCallback callback) {
        if (!isSupported() || !enabled || isShowing()) {
            notifyCallback(callback, false);
            return;
        }
        if (hasSnapshot()) {
            notifyCallback(callback, true);
            return;
        }
        if (capturing) {
            if (callback != null) {
                pendingCaptureCallbacks.add(callback);
            }
            return;
        }
        if (
            !view.isAttachedToWindow() ||
            !view.isShown() ||
            view.getWindowVisibility() != View.VISIBLE ||
            (window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0
        ) {
            notifyCallback(callback, false);
            return;
        }

        int currentWidth = view.getWidth();
        int currentHeight = view.getHeight();
        if (currentWidth <= 0 || currentHeight <= 0) {
            notifyCallback(callback, false);
            return;
        }

        int[] origin = new int[2];
        view.getLocationInWindow(origin);
        Rect area = new Rect(origin[0], origin[1], origin[0] + currentWidth, origin[1] + currentHeight);
        float scale = Math.min(0.5f, (float) config.maxEdge / Math.max(currentWidth, currentHeight));
        int targetWidth = Math.max(1, Math.round(currentWidth * scale));
        int targetHeight = Math.max(1, Math.round(currentHeight * scale));
        int orientation = view.getResources().getConfiguration().orientation;

        long request = ++captureGeneration;
        capturing = true;
        if (callback != null) {
            pendingCaptureCallbacks.add(callback);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            requestPixelCopy(request, area, targetWidth, targetHeight, currentWidth, currentHeight, orientation);
        } else {
            capturing = false;
            flushCaptureCallbacks(false);
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void requestPixelCopy(
        long request,
        Rect area,
        int targetWidth,
        int targetHeight,
        int currentWidth,
        int currentHeight,
        int orientation
    ) {
        try {
            Bitmap raw = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
            PixelCopy.request(
                window,
                area,
                raw,
                result -> {
                    if (captureGeneration != request) {
                        raw.recycle();
                        return;
                    }
                    capturing = false;
                    if (result != PixelCopy.SUCCESS || !enabled || isShowing()) {
                        raw.recycle();
                        flushCaptureCallbacks(false);
                        return;
                    }
                    Bitmap compact = null;
                    try {
                        compact = raw.copy(Bitmap.Config.RGB_565, false);
                    } catch (OutOfMemoryError ignored) {
                        // Fall back to ARGB_8888 when RAM is too tight for a second allocation.
                    }
                    if (compact != null) {
                        raw.recycle();
                        bitmap = compact;
                    } else {
                        bitmap = raw;
                    }
                    width = currentWidth;
                    height = currentHeight;
                    capturedOrientation = orientation;
                    flushCaptureCallbacks(true);
                },
                mainHandler
            );
        } catch (IllegalArgumentException | OutOfMemoryError ignored) {
            // The window surface can already be tearing down during background transitions.
            capturing = false;
            flushCaptureCallbacks(false);
        }
    }

    void show() {
        if (!view.isAttachedToWindow() || view.getVisibility() != View.VISIBLE) {
            return;
        }
        dismissOverlay(false);
        int token = ++showToken;
        enableOffscreenPreRasterIfConfigured();

        if (
            enabled &&
            hasSnapshot() &&
            width == view.getWidth() &&
            height == view.getHeight() &&
            view.getParent() instanceof ViewGroup parent
        ) {
            overlay = new ImageView(view.getContext());
            overlay.setScaleType(ImageView.ScaleType.FIT_XY);
            overlay.setAlpha(OVERLAY_ALPHA);
            overlay.setImageBitmap(bitmap);
            overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            overlay.setClickable(config.blockTouchDuringPreview);
            parent.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);

            // Wait until the Window is visible and WebView executes its first visible draw
            // (recreating the reclaimed draw functor and restoring tile memory) before syncing.
            awaitingFirstDraw = true;
            view.getViewTreeObserver().addOnDrawListener(firstVisibleDrawListener);
            mainHandler.postDelayed(timeout, config.maxVisibleMs);
            return;
        }

        if (config.maxDrawWaitMs <= 0) {
            restoreOffscreenPreRaster();
            view.invalidate();
            return;
        }

        // Without a matching snapshot, briefly hold the first draw while waking the renderer.
        holdingDraw = true;
        view.getViewTreeObserver().addOnPreDrawListener(holdDraw);
        mainHandler.postDelayed(timeout, config.maxDrawWaitMs);
        view.postVisualStateCallback(
            token,
            new WebView.VisualStateCallback() {
                @Override
                public void onComplete(long requestId) {
                    if (requestId != showToken || !holdingDraw) {
                        return;
                    }
                    finishResume(false);
                }
            }
        );
    }

    void onActivityResumed() {
        if (isShowing()) {
            // Ensure a visible draw pass is scheduled so firstVisibleDrawListener always runs.
            view.invalidate();
        } else {
            discardCapture();
        }
    }

    /**
     * Detaches any in-progress overlay when the Activity stops again before reveal finishes
     * (e.g. a brief lock-screen wake), preserving the snapshot bitmap for the real resume.
     */
    boolean onActivityStopped() {
        if (!isShowing()) {
            return false;
        }
        dismissOverlay(false);
        return true;
    }

    void onOrientationChanged(int orientation) {
        if (isShowing() && orientation != capturedOrientation) {
            clear();
        }
    }

    void onPaintConfirmed(int token) {
        if (token != showToken || !awaitingPaintConfirm || overlay == null) {
            return;
        }
        awaitingPaintConfirm = false;
        waitForVisualState(token);
    }

    void discardUnused() {
        if (!isShowing()) {
            discardCapture();
        }
    }

    void clear() {
        dismissOverlay(true);
    }

    private void startReadinessBarrier(int token) {
        if (token != showToken || overlay == null) {
            return;
        }
        view.invalidate();
        if (paintRequester != null && paintRequester.requestResumePaint(token)) {
            awaitingPaintConfirm = true;
            return;
        }
        waitForVisualState(token);
    }

    private void waitForVisualState(int token) {
        if (token != showToken || overlay == null) {
            return;
        }
        view.invalidate();
        view.postVisualStateCallback(
            token,
            new WebView.VisualStateCallback() {
                @Override
                public void onComplete(long requestId) {
                    if (requestId != showToken || overlay == null) {
                        return;
                    }
                    waitForFrameCommits(token, config.commitFrames);
                }
            }
        );
    }

    private void waitForFrameCommits(int token, int remaining) {
        if (token != showToken || overlay == null) {
            return;
        }
        if (remaining <= 0) {
            reveal(token);
            return;
        }
        Runnable next = () -> waitForFrameCommits(token, remaining - 1);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && view.isHardwareAccelerated()) {
            view.getViewTreeObserver().registerFrameCommitCallback(next);
        } else {
            view.postOnAnimation(next);
        }
        view.invalidate();
    }

    private void reveal(int token) {
        if (token != showToken || overlay == null || revealing) {
            return;
        }
        revealing = true;
        // Let taps reach the live WebView immediately as the preview fades away.
        overlay.setClickable(false);
        if (config.fadeDurationMs <= 0) {
            finishResume(true);
            return;
        }
        overlay
            .animate()
            .alpha(0f)
            .setDuration(config.fadeDurationMs)
            .setInterpolator(new AccelerateInterpolator(1.5f))
            .withEndAction(() -> {
                if (token == showToken) {
                    finishResume(true);
                }
            })
            .start();
    }

    private void finishResume(boolean clearBitmap) {
        dismissOverlay(clearBitmap);
        view.invalidate();
    }

    private void dismissOverlay(boolean clearBitmap) {
        showToken++;
        mainHandler.removeCallbacks(timeout);
        removeFirstDrawListener();
        awaitingPaintConfirm = false;
        revealing = false;
        restoreOffscreenPreRaster();
        if (holdingDraw) {
            holdingDraw = false;
            ViewTreeObserver observer = view.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(holdDraw);
            }
        }
        if (overlay != null) {
            overlay.animate().cancel();
            overlay.setImageDrawable(null);
            if (overlay.getParent() instanceof ViewGroup parent) {
                parent.removeView(overlay);
            }
            overlay = null;
        }
        if (clearBitmap) {
            discardCapture();
        }
    }

    private void removeFirstDrawListener() {
        awaitingFirstDraw = false;
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnDrawListener(firstVisibleDrawListener);
        }
    }

    private void discardCapture() {
        captureGeneration++;
        capturing = false;
        bitmap = null;
        width = 0;
        height = 0;
        capturedOrientation = 0;
        flushCaptureCallbacks(false);
    }

    private void enableOffscreenPreRasterIfConfigured() {
        if (!config.offscreenPreRaster || offscreenPreRasterForced) {
            return;
        }
        if (!view.getSettings().getOffscreenPreRaster()) {
            offscreenPreRasterForced = true;
            view.getSettings().setOffscreenPreRaster(true);
        }
    }

    private void restoreOffscreenPreRaster() {
        if (!offscreenPreRasterForced) {
            return;
        }
        offscreenPreRasterForced = false;
        view.getSettings().setOffscreenPreRaster(false);
    }

    private void flushCaptureCallbacks(boolean captured) {
        if (pendingCaptureCallbacks.isEmpty()) {
            return;
        }
        List<CaptureCallback> callbacks = new ArrayList<>(pendingCaptureCallbacks);
        pendingCaptureCallbacks.clear();
        for (CaptureCallback callback : callbacks) {
            callback.onComplete(captured);
        }
    }

    private static void notifyCallback(@Nullable CaptureCallback callback, boolean captured) {
        if (callback != null) {
            callback.onComplete(captured);
        }
    }
}
