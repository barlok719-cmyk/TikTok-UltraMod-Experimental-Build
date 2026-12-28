package app.revanced.extension.tiktok.inspector;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.revanced.extension.tiktok.settings.Settings;
import app.revanced.extension.tiktok.snow.SnowOverlay;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Opt-in, manual runtime UI inspector.
 *
 * Captures only structural View metadata. It deliberately never reads text,
 * content descriptions, tags, accessibility node text, listeners, network data,
 * account data, or user content. Nothing is transmitted off-device.
 */
public final class RuntimeInspector {
    private static final String TAG = "UltraModInspectorOverlay";
    private static final int MAX_NODES = 500;
    private static final int MAX_DEPTH = 10;
    private static final Map<Activity, View> OVERLAYS = new WeakHashMap<>();
    private static final Map<String, Integer> HOOK_COUNTS = new HashMap<>();
    private static final ArrayDeque<String> RECENT_HOOKS = new ArrayDeque<>();
    private static final int MAX_HOOK_EVENTS = 200;
    private static final int MAX_HOOK_KEYS = 128;
    private static volatile boolean enabled;
    private static boolean registered;

    private RuntimeInspector() { }

    public static synchronized void initialize(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        if (!(appContext instanceof Application)) return;
        Application application = (Application) appContext;

        // Both overlays register from the actual TikTok startup path, not from the settings page.
        enabled = Settings.INSPECTOR_ENABLED.get();
        SnowOverlay.initialize(application);
        if (registered) return;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityResumed(Activity activity) {
                if (enabled && !isSettingsActivity(activity)) {
                    View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                    if (decor != null) decor.post(() -> attachOverlay(activity));
                }
            }
            @Override public void onActivityPaused(Activity activity) {
                removeOverlay(activity);
            }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) {
                removeOverlay(activity);
            }
        });
        registered = true;
    }

    /** Record a selected runtime hook while Inspector is enabled. Never pass user content. */
    public static void recordHook(String category, String owner, String method, View view) {
        if (!enabled) return;
        String key = safe(category) + "/" + safe(owner) + "->" + safe(method);
        String viewInfo = "view=null";
        if (view != null) {
            String id = view.getId() == View.NO_ID ? "NO_ID" : "0x" + Integer.toHexString(view.getId());
            String resource = "-";
            try {
                if (view.getId() != View.NO_ID) resource = view.getResources().getResourceEntryName(view.getId());
            } catch (Exception ignored) { }
            viewInfo = "view=" + view.getClass().getName() + " id=" + id + "/" + resource
                    + " attached=" + view.isAttachedToWindow() + " visibility=" + visibility(view.getVisibility());
        }
        synchronized (HOOK_COUNTS) {
            if (HOOK_COUNTS.containsKey(key) || HOOK_COUNTS.size() < MAX_HOOK_KEYS) {
                HOOK_COUNTS.put(key, HOOK_COUNTS.containsKey(key) ? HOOK_COUNTS.get(key) + 1 : 1);
            }
            if (RECENT_HOOKS.size() >= MAX_HOOK_EVENTS) RECENT_HOOKS.removeFirst();
            RECENT_HOOKS.addLast("elapsedRealtimeNs=" + SystemClock.elapsedRealtimeNanos() + " | " + key + " | " + viewInfo);
        }
    }

    private static String safe(String value) {
        if (value == null) return "unknown";
        return value.replace('\n', '_').replace('\r', '_').replace('|', '_');
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            synchronized (OVERLAYS) {
                for (Activity activity : OVERLAYS.keySet().toArray(new Activity[0])) {
                    if (activity != null) removeOverlay(activity);
                }
                OVERLAYS.clear();
            }
        }
    }

    private static boolean isSettingsActivity(Activity activity) {
        return activity == null || activity.getClass().getName().equals(
                "com.bytedance.ies.ugc.aweme.commercialize.compliance.personalization.AdPersonalizationActivity");
    }

    private static void attachOverlay(Activity activity) {
        if (!enabled || activity == null || isSettingsActivity(activity)) return;
        Window window = activity.getWindow();
        if (window == null) return;
        View decor = window.getDecorView();
        if (!(decor instanceof ViewGroup)) return;
        synchronized (OVERLAYS) {
            View existing = OVERLAYS.get(activity);
            if (existing != null && existing.getParent() != null) return;
            TextView control = new TextView(activity);
            control.setText("UM · СНИМОК");
            control.setTextColor(Color.WHITE);
            control.setTextSize(11);
            control.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            control.setGravity(Gravity.CENTER);
            control.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xEE6336A0);
            bg.setCornerRadius(dp(activity, 22));
            bg.setStroke(dp(activity, 1), 0xFFD8B8FF);
            control.setBackground(bg);
            control.setTag(TAG);
            control.setElevation(dp(activity, 8));
            control.setContentDescription("UltraMod Inspector: сделать снимок структуры экрана");
            control.setOnClickListener(v -> captureAndShow(activity));
            control.setOnLongClickListener(v -> {
                Settings.INSPECTOR_ENABLED.save(false);
                setEnabled(false);
                return true;
            });
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            params.topMargin = dp(activity, 90);
            params.rightMargin = dp(activity, 10);
            ((ViewGroup) decor).addView(control, params);
            OVERLAYS.put(activity, control);
        }
    }

    private static void removeOverlay(Activity activity) {
        if (activity == null) return;
        synchronized (OVERLAYS) {
            View view = OVERLAYS.remove(activity);
            if (view != null && view.getParent() instanceof ViewGroup) {
                ((ViewGroup) view.getParent()).removeView(view);
            }
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static void captureAndShow(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        Window window = activity.getWindow();
        View root = window != null ? window.getDecorView() : null;
        if (root == null) return;
        String report = buildReport(activity, root);
        saveReport(activity, report);
        showReport(activity, report);
    }

    private static String buildReport(Activity activity, View root) {
        StringBuilder out = new StringBuilder(24000);
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date());
        out.append("ULTRAMOD INSPECTOR — VIEW TREE SNAPSHOT\n");
        out.append("Time: ").append(time).append('\n');
        out.append("Activity: ").append(activity.getClass().getName()).append('\n');
        out.append("Root: ").append(root.getClass().getName())
                .append(" size=").append(root.getWidth()).append('x').append(root.getHeight()).append("\n\n");
        out.append("Fields: index, parent, depth, class, resource-id, visibility, bounds, clickable, long-clickable, focusable, enabled, children\n");
        out.append("Privacy: no text/content descriptions/tags/listeners/account data/network data are collected.\n\n");
        int[] count = {0};
        appendNode(root, -1, 0, out, count);
        out.append("\nCaptured nodes: ").append(count[0]);
        if (count[0] >= MAX_NODES) out.append(" (limit reached)");
        out.append("\nDepth limit: ").append(MAX_DEPTH);
        appendHookEvents(out);
        return out.toString();
    }

    private static void appendNode(View view, int parent, int depth, StringBuilder out, int[] count) {
        if (view == null || count[0] >= MAX_NODES || depth > MAX_DEPTH) return;
        // Skip only the inspector control itself; never inspect arbitrary view text or tags.
        if (TAG.equals(view.getTag())) return;
        int index = count[0]++;
        String id = view.getId() == View.NO_ID ? "NO_ID" : "0x" + Integer.toHexString(view.getId());
        String resource = "-";
        try {
            if (view.getId() != View.NO_ID) resource = view.getResources().getResourceEntryName(view.getId());
        } catch (Exception ignored) { }
        out.append(index).append(" | parent=").append(parent)
                .append(" | depth=").append(depth)
                .append(" | ").append(view.getClass().getName())
                .append(" | id=").append(id).append('/').append(resource)
                .append(" | vis=").append(visibility(view.getVisibility()))
                .append(" | bounds=").append(view.getLeft()).append(',').append(view.getTop())
                .append(',').append(view.getRight()).append(',').append(view.getBottom())
                .append(" | click=").append(view.isClickable())
                .append(" | longClick=").append(view.isLongClickable())
                .append(" | focus=").append(view.isFocusable())
                .append(" | enabled=").append(view.isEnabled())
                .append(" | children=").append(view instanceof ViewGroup ? ((ViewGroup) view).getChildCount() : 0)
                .append('\n');
        if (view instanceof ViewGroup && depth < MAX_DEPTH) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount() && count[0] < MAX_NODES; i++) {
                appendNode(group.getChildAt(i), index, depth + 1, out, count);
            }
        }
    }

    private static void appendHookEvents(StringBuilder out) {
        out.append("\n\nRUNTIME HOOK COUNTS\n");
        synchronized (HOOK_COUNTS) {
            if (HOOK_COUNTS.isEmpty()) out.append("No selected hook events observed yet.\n");
            for (Map.Entry<String, Integer> entry : HOOK_COUNTS.entrySet()) {
                out.append(entry.getKey()).append(" = ").append(entry.getValue()).append('\n');
            }
            out.append("\nRECENT HOOK EVENTS (max ").append(MAX_HOOK_EVENTS).append(")\n");
            for (String event : RECENT_HOOKS) out.append(event).append('\n');
        }
    }

    private static String visibility(int value) {
        if (value == View.VISIBLE) return "VISIBLE";
        if (value == View.INVISIBLE) return "INVISIBLE";
        if (value == View.GONE) return "GONE";
        return "UNKNOWN(" + value + ")";
    }

    private static void saveReport(Activity activity, String report) {
        try {
            File directory = new File(activity.getFilesDir(), "ultramod-inspector");
            if (!directory.exists() && !directory.mkdirs()) return;
            File file = new File(directory, "last-view-tree.txt");
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(file, false), StandardCharsets.UTF_8))) {
                writer.write(report);
            }
        } catch (Exception ignored) {
            // Diagnostics must never interfere with the host application.
        }
    }

    public static void showLastReport(Activity activity) {
        if (activity == null) return;
        File file = new File(new File(activity.getFilesDir(), "ultramod-inspector"), "last-view-tree.txt");
        if (!file.isFile()) {
            new AlertDialog.Builder(activity).setTitle("UltraMod Inspector")
                    .setMessage("Снимков пока нет. Включи инспектор, вернись в ленту и нажми плавающую кнопку «UM · СНИМОК».")
                    .setPositiveButton("Закрыть", null).show();
            return;
        }
        try {
            byte[] bytes = new byte[(int) Math.min(file.length(), 500000)];
            try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
                int read = input.read(bytes);
                String report = new String(bytes, 0, Math.max(0, read), StandardCharsets.UTF_8);
                showReport(activity, report);
            }
        } catch (Exception error) {
            new AlertDialog.Builder(activity).setTitle("UltraMod Inspector")
                    .setMessage("Не удалось прочитать локальный отчёт: " + error.getClass().getSimpleName())
                    .setPositiveButton("Закрыть", null).show();
        }
    }

    private static void showReport(Activity activity, String report) {
        TextView text = new TextView(activity);
        text.setText(report);
        text.setTextColor(0xFFEDE7F5);
        text.setTextSize(10);
        text.setTypeface(Typeface.MONOSPACE);
        text.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(text);
        new AlertDialog.Builder(activity)
                .setTitle("UltraMod Inspector · снимок")
                .setView(scroll)
                .setPositiveButton("Закрыть", null)
                .setNeutralButton("Копировать", (dialog, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("UltraMod Inspector", report));
                })
                .show();
    }
}
