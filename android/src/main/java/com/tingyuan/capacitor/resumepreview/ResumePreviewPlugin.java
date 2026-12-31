package com.tingyuan.capacitor.resumepreview;

import android.app.Activity;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.getcapacitor.Bridge;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginHandle;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "ResumePreview")
public class ResumePreviewPlugin extends Plugin {
    static final String PLUGIN_ID = "ResumePreview";

    private ResumePreviewConfig config;
    private ResumePreviewController controller;
    private Context appContext;
    private ComponentCallbacks2 memoryCallbacks;
    private ViewTreeObserver.OnWindowFocusChangeListener windowFocusListener;

    private int lastNightMode;
    private long stoppedAt;
    private volatile boolean stopped;
    private volatile boolean trimmedInBackground;

    @Override
    public void load() {
        Activity activity = getActivity();
        Bridge bridge = getBridge();
        WebView webView = bridge != null ? bridge.getWebView() : null;
        if (activity == null || webView == null) {
            return;
        }

        config = ResumePreviewConfig.from(getConfig());
        controller = new ResumePreviewController(activity.getWindow(), webView, config, this::requestResumePaint);
        lastNightMode = getCurrentNightMode(activity);

        windowFocusListener = hasFocus -> {
            Activity current = getActivity();
            if (controller == null || current == null || current.isFinishing() || current.isChangingConfigurations()) {
                return;
            }
            if (hasFocus) {
                controller.discardUnused();
            } else {
                controller.capture(null);
            }
        };
        webView.getViewTreeObserver().addOnWindowFocusChangeListener(windowFocusListener);

        appContext = activity.getApplicationContext();
        memoryCallbacks = new ComponentCallbacks2() {
            @Override
            @SuppressWarnings("deprecation")
            public void onTrimMemory(int level) {
                // Chromium trims WebView tile memory at these levels while hidden, which is precisely
                // when the compact in-memory snapshot is needed on the next foreground resume.
                if (stopped && level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) {
                    trimmedInBackground = true;
                }
            }

            @Override
            public void onConfigurationChanged(@NonNull Configuration newConfig) {
                // Handled via handleOnConfigurationChanged on the Activity lifecycle.
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onLowMemory() {
                if (stopped) {
                    trimmedInBackground = true;
                }
            }
        };
        appContext.registerComponentCallbacks(memoryCallbacks);
    }

    @Override
    protected void handleOnPause() {
        Activity activity = getActivity();
        if (controller != null && activity != null && !activity.isFinishing() && !activity.isChangingConfigurations()) {
            controller.capture(null);
        }
        super.handleOnPause();
    }

    @Override
    protected void handleOnStop() {
        stopped = true;
        stoppedAt = SystemClock.elapsedRealtime();
        boolean interruptedResume = controller != null && controller.onActivityStopped();
        if (interruptedResume) {
            trimmedInBackground = true;
        }
        super.handleOnStop();
    }

    @Override
    protected void handleOnRestart() {
        super.handleOnRestart();
        if (controller == null || config == null) {
            return;
        }
        Activity activity = getActivity();
        if (activity != null) {
            syncNightMode(getCurrentNightMode(activity));
        }
        boolean shouldShow =
            stopped &&
            (trimmedInBackground ||
                (stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt >= config.minBackgroundMs));
        stopped = false;
        trimmedInBackground = false;
        if (shouldShow) {
            controller.show();
        }
    }

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        Activity activity = getActivity();
        if (activity != null) {
            syncNightMode(getCurrentNightMode(activity));
        }
        if (controller != null) {
            controller.onActivityResumed();
        }
    }

    @Override
    protected void handleOnConfigurationChanged(Configuration newConfig) {
        super.handleOnConfigurationChanged(newConfig);
        if (newConfig != null) {
            syncNightMode(newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK);
            if (controller != null) {
                controller.onOrientationChanged(newConfig.orientation);
            }
        }
    }

    @Override
    protected void handleOnDestroy() {
        if (appContext != null && memoryCallbacks != null) {
            appContext.unregisterComponentCallbacks(memoryCallbacks);
            memoryCallbacks = null;
        }
        Bridge bridge = getBridge();
        WebView webView = bridge != null ? bridge.getWebView() : null;
        if (webView != null && windowFocusListener != null) {
            ViewTreeObserver observer = webView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnWindowFocusChangeListener(windowFocusListener);
            }
            windowFocusListener = null;
        }
        if (controller != null) {
            controller.clear();
            controller = null;
        }
        super.handleOnDestroy();
    }

    @PluginMethod
    public void setEnabled(PluginCall call) {
        boolean enabled = Boolean.TRUE.equals(call.getBoolean("enabled", true));
        boolean reset = Boolean.TRUE.equals(call.getBoolean("reset", false));
        runOnUi(() -> {
            if (controller != null) {
                controller.setEnabled(enabled, reset);
            }
            call.resolve();
        }, call);
    }

    @PluginMethod
    public void invalidate(PluginCall call) {
        runOnUi(() -> {
            if (controller != null) {
                controller.clear();
            }
            call.resolve();
        }, call);
    }

    @PluginMethod
    public void capture(PluginCall call) {
        Activity activity = getActivity();
        if (activity == null) {
            JSObject result = new JSObject();
            result.put("captured", false);
            call.resolve(result);
            return;
        }
        activity.runOnUiThread(() -> {
            if (controller == null) {
                JSObject result = new JSObject();
                result.put("captured", false);
                call.resolve(result);
                return;
            }
            controller.capture(captured -> {
                JSObject result = new JSObject();
                result.put("captured", captured);
                call.resolve(result);
            });
        });
    }

    @PluginMethod
    public void getState(PluginCall call) {
        runOnUi(() -> {
            JSObject state = new JSObject();
            state.put("supported", ResumePreviewController.isSupported());
            state.put("enabled", controller != null && controller.isEnabled());
            state.put("hasSnapshot", controller != null && controller.hasSnapshot());
            state.put("showing", controller != null && controller.isShowing());
            call.resolve(state);
        }, call);
    }

    /** Internal callback invoked by the automatic double-rAF paint readiness check. */
    @PluginMethod
    public void confirmResumePaint(PluginCall call) {
        Integer token = call.getInt("token");
        if (token != null) {
            Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    if (controller != null) {
                        controller.onPaintConfirmed(token);
                    }
                });
            }
        }
        call.resolve();
    }

    /**
     * Optional native helper for host apps overriding {@code MainActivity.onUserLeaveHint()}
     * or {@code MainActivity.moveTaskToBack(boolean)} to capture slightly earlier than {@code onPause()}.
     */
    public static void capture(@Nullable Bridge bridge) {
        ResumePreviewPlugin plugin = findPlugin(bridge);
        if (plugin == null) {
            return;
        }
        Activity activity = plugin.getActivity();
        if (activity != null && !activity.isFinishing() && !activity.isChangingConfigurations()) {
            activity.runOnUiThread(() -> {
                if (plugin.controller != null) {
                    plugin.controller.capture(null);
                }
            });
        }
    }

    /**
     * Optional native helper for host apps that change native themes or window backgrounds
     * dynamically inside {@code MainActivity}.
     */
    public static void invalidate(@Nullable Bridge bridge) {
        ResumePreviewPlugin plugin = findPlugin(bridge);
        if (plugin == null) {
            return;
        }
        Activity activity = plugin.getActivity();
        if (activity != null) {
            activity.runOnUiThread(() -> {
                if (plugin.controller != null) {
                    plugin.controller.clear();
                }
            });
        }
    }

    /**
     * Optional native helper to toggle resume preview directly from Android code.
     */
    public static void setEnabled(@Nullable Bridge bridge, boolean enabled, boolean reset) {
        ResumePreviewPlugin plugin = findPlugin(bridge);
        if (plugin == null) {
            return;
        }
        Activity activity = plugin.getActivity();
        if (activity != null) {
            activity.runOnUiThread(() -> {
                if (plugin.controller != null) {
                    plugin.controller.setEnabled(enabled, reset);
                }
            });
        }
    }

    private boolean requestResumePaint(int token) {
        Bridge bridge = getBridge();
        WebView webView = bridge != null ? bridge.getWebView() : null;
        if (webView == null) {
            return false;
        }
        String script =
            "(function(t){"
                + "var c=window.Capacitor;"
                + "if(!c||typeof c.nativePromise!=='function'){return false;}"
                + "var done=function(){c.nativePromise('"
                + PLUGIN_ID
                + "','confirmResumePaint',{token:t}).catch(function(){});};"
                + "if(typeof requestAnimationFrame==='function'){"
                + "requestAnimationFrame(function(){requestAnimationFrame(done);});"
                + "}else{done();}"
                + "return true;"
                + "})("
                + token
                + ")";
        webView.evaluateJavascript(script, value -> {
            if (!"true".equals(value) && controller != null) {
                // Fall back immediately to VisualStateCallback if Capacitor bridge isn't present.
                controller.onPaintConfirmed(token);
            }
        });
        return true;
    }

    private void syncNightMode(int nightMode) {
        if (nightMode != lastNightMode) {
            lastNightMode = nightMode;
            if (controller != null) {
                controller.clear();
            }
        }
    }

    private void runOnUi(Runnable action, PluginCall call) {
        Activity activity = getActivity();
        if (activity == null) {
            call.resolve();
            return;
        }
        activity.runOnUiThread(action);
    }

    private static int getCurrentNightMode(Activity activity) {
        return activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    }

    @Nullable
    private static ResumePreviewPlugin findPlugin(@Nullable Bridge bridge) {
        if (bridge == null) {
            return null;
        }
        PluginHandle handle = bridge.getPlugin(PLUGIN_ID);
        if (handle != null && handle.getInstance() instanceof ResumePreviewPlugin plugin) {
            return plugin;
        }
        return null;
    }
}
