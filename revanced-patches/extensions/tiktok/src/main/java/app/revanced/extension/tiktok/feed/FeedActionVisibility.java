package app.revanced.extension.tiktok.feed;

import android.app.Activity;
import android.app.Application;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * Diagnostic-only feed action probe.
 *
 * TikTok may display the same feed cell in MainActivity or DetailActivity. Track the
 * foreground feed window through Application lifecycle callbacks and report each target
 * resource separately before enabling any visibility changes.
 */
public final class FeedActionVisibility {
    private static final String TAG = "UltraMod-FeedUI";
    private static final String MAIN_ACTIVITY =
            "com.ss.android.ugc.aweme.main.MainActivity";
    private static final String DETAIL_ACTIVITY =
            "com.ss.android.ugc.aweme.detail.ui.DetailActivity";
    private static final String CELL_ROOT_ID = "view_rootview";

    // Deliberately diagnostic-only. Do not hide views until 48.1.2 mappings are verified.
    private static final boolean DIAGNOSTIC_ONLY = true;

    private static final String[] ALL_TARGET_IDS = {
            "gf_", "gfb", "gfa",
            "ex0", "er0", "eqz",
            "ie6", "id5", "id4",
            "wjj", "wfq", "wfp",
            "ifn", "pss"
    };

    private static final Map<String, Integer> RESOURCE_IDS = new HashMap<>();
    private static WeakReference<Activity> activeActivity = new WeakReference<>(null);
    private static WeakReference<View> activeRoot = new WeakReference<>(null);
    private static ViewTreeObserver.OnGlobalLayoutListener activeListener;
    private static boolean callbacksRegistered;
    private static boolean installed;
    private static String lastDiagnostic = "Ожидание активной ленты";
    private static int lastTargetCount;
    private static int lastResolvedCount;
    private static int lastCellCount;

    private static final Application.ActivityLifecycleCallbacks LIFECYCLE =
            new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityCreated(Activity activity, android.os.Bundle state) { }
        @Override public void onActivityStarted(Activity activity) { }

        @Override
        public void onActivityResumed(Activity activity) {
            if (isFeedActivity(activity)) {
                activity.getWindow().getDecorView().post(() -> installNow(activity));
            }
        }

        @Override
        public void onActivityPaused(Activity activity) {
            Activity current = activeActivity.get();
            if (current == activity) detachActiveRoot();
        }

        @Override public void onActivityStopped(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, android.os.Bundle state) { }
        @Override public void onActivityDestroyed(Activity activity) {
            Activity current = activeActivity.get();
            if (current == activity) detachActiveRoot();
        }
    };

    private FeedActionVisibility() { }

    /** Called from MainActivity.onCreate; lifecycle callbacks also capture DetailActivity. */
    public static void install(Activity activity) {
        if (activity == null || activity.getApplication() == null) return;
        synchronized (FeedActionVisibility.class) {
            if (!callbacksRegistered) {
                activity.getApplication().registerActivityLifecycleCallbacks(LIFECYCLE);
                callbacksRegistered = true;
                installed = true;
            }
        }
        // onCreate may run before the Activity is resumed. The lifecycle callback installs
        // the listener once this window actually reaches the foreground.
        if (activity.getClass().getName().equals(MAIN_ACTIVITY)
                && !activity.isFinishing() && activity.getWindow() != null) {
            activity.getWindow().getDecorView().post(() -> {
                if (activity.hasWindowFocus()) installNow(activity);
            });
        }
    }

    private static boolean isFeedActivity(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.getWindow() == null) return false;
        String name = activity.getClass().getName();
        return MAIN_ACTIVITY.equals(name) || DETAIL_ACTIVITY.equals(name);
    }

    private static void installNow(Activity activity) {
        if (!isFeedActivity(activity)) return;
        View root = activity.findViewById(android.R.id.content);
        if (root == null) {
            Log.w(TAG, "No content root for " + activity.getClass().getName());
            return;
        }

        detachActiveRoot();
        activeActivity = new WeakReference<>(activity);
        activeRoot = new WeakReference<>(root);
        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer.isAlive()) {
            activeListener = () -> apply(activity, root);
            observer.addOnGlobalLayoutListener(activeListener);
        }
        apply(activity, root);
    }

    private static void detachActiveRoot() {
        View root = activeRoot.get();
        ViewTreeObserver.OnGlobalLayoutListener listener = activeListener;
        if (root != null && listener != null) {
            ViewTreeObserver observer = root.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnGlobalLayoutListener(listener);
        }
        activeListener = null;
        activeRoot = new WeakReference<>(null);
        activeActivity = new WeakReference<>(null);
    }

    /** Status displayed in the Feed page of UltraMod settings. */
    public static String diagnosticSummary() {
        return lastDiagnostic;
    }

    /** Kept for the existing settings callback; refreshes the currently active feed root. */
    public static void refresh() {
        Activity activity = activeActivity.get();
        View root = activeRoot.get();
        if (activity != null && root != null) root.post(() -> apply(activity, root));
    }

    private static void apply(Activity activity, View root) {
        if (activity == null || root == null || activity.isFinishing()) return;

        Map<String, int[]> counts = new HashMap<>();
        Map<String, String> parents = new HashMap<>();
        for (String name : ALL_TARGET_IDS) counts.put(name, new int[2]); // [all, inside cell]
        int[] cells = new int[1];
        try {
            scanTree(activity, root, counts, parents, cells);
            int resolved = resolvedIdCount(activity);
            int matched = 0;
            for (int[] value : counts.values()) matched += value[0];

            StringBuilder report = new StringBuilder();
            report.append("Окно: ").append(activity.getClass().getSimpleName())
                    .append(" · root#").append(Integer.toHexString(System.identityHashCode(root)))
                    .append("\nЯчеек ").append(cells[0])
                    .append(" · совпадений ").append(matched)
                    .append(" · ID ").append(resolved).append('/').append(ALL_TARGET_IDS.length)
                    .append("\n");
            for (int i = 0; i < ALL_TARGET_IDS.length; i++) {
                String name = ALL_TARGET_IDS[i];
                int[] value = counts.get(name);
                if (i > 0) report.append("  ");
                report.append(name).append(':').append(value[0])
                        .append("(яч ").append(value[1]).append(')');
                String parent = parents.get(name);
                if (parent != null) report.append('@').append(parent);
                if (i == 6) report.append("\n");
            }
            report.append("\nРежим: диагностика, скрытие выключено");

            lastResolvedCount = resolved;
            lastTargetCount = matched;
            lastCellCount = cells[0];
            String summary = report.toString();
            if (!summary.equals(lastDiagnostic)) {
                lastDiagnostic = summary;
                Log.d(TAG, summary.replace('\n', ' '));
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "Feed hierarchy diagnostic failed", error);
            lastDiagnostic = "Ошибка диагностики: " + error.getClass().getSimpleName();
        }
    }

    private static void scanTree(Activity activity, View view,
                                 Map<String, int[]> counts, Map<String, String> parents,
                                 int[] cells) {
        String entryName = resourceEntryName(activity, view.getId());
        boolean isCellRoot = CELL_ROOT_ID.equals(entryName);
        if (isCellRoot) cells[0]++;

        if (view.getId() != View.NO_ID && view.getId() != 0) {
            for (String name : ALL_TARGET_IDS) {
                int targetId = resourceId(activity, name);
                if (targetId != 0 && view.getId() == targetId) {
                    int[] value = counts.get(name);
                    value[0]++;
                    if (isInsideCell(activity, view)) value[1]++;
                    if (!parents.containsKey(name)) parents.put(name, parentDescription(activity, view));
                }
            }
        }

        if (!DIAGNOSTIC_ONLY) {
            // Intentionally reserved for a later, version-verified implementation.
            // No visibility mutations are allowed in this diagnostic revision.
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                scanTree(activity, group.getChildAt(i), counts, parents, cells);
            }
        }
    }

    private static boolean isInsideCell(Activity activity, View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent instanceof View) {
            View ancestor = (View) parent;
            if (CELL_ROOT_ID.equals(resourceEntryName(activity, ancestor.getId()))) return true;
            if (ancestor.getId() == android.R.id.content) break;
            parent = ancestor.getParent();
        }
        return false;
    }

    private static String parentDescription(Activity activity, View view) {
        StringBuilder result = new StringBuilder();
        android.view.ViewParent parent = view.getParent();
        int depth = 0;
        while (parent instanceof View && depth < 3) {
            View ancestor = (View) parent;
            if (depth > 0) result.append('/');
            String name = resourceEntryName(activity, ancestor.getId());
            result.append(name.isEmpty() ? ancestor.getClass().getSimpleName() : name);
            if (CELL_ROOT_ID.equals(name) || ancestor.getId() == android.R.id.content) break;
            parent = ancestor.getParent();
            depth++;
        }
        return result.length() == 0 ? "root?" : result.toString();
    }

    private static String resourceEntryName(Activity activity, int id) {
        if (id == View.NO_ID || id == 0) return "";
        try {
            return activity.getResources().getResourceEntryName(id);
        } catch (Resources.NotFoundException ignored) {
            return "";
        }
    }

    private static int resourceId(Activity activity, String name) {
        String key = activity.getPackageName() + ":id/" + name;
        Integer cached = RESOURCE_IDS.get(key);
        if (cached != null) return cached;
        int resolved;
        try {
            resolved = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        } catch (Resources.NotFoundException error) {
            resolved = 0;
            Log.w(TAG, "Could not resolve resource id: " + name, error);
        }
        RESOURCE_IDS.put(key, resolved);
        return resolved;
    }

    private static int resolvedIdCount(Activity activity) {
        int count = 0;
        for (String name : ALL_TARGET_IDS) {
            if (resourceId(activity, name) != 0) count++;
        }
        return count;
    }
}

// Diagnostic APK build trigger: source behavior remains unchanged.
