package app.revanced.extension.tiktok.feed;

import android.app.Activity;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import app.revanced.extension.tiktok.settings.Settings;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Hides selected feed controls by their resource IDs.
 *
 * TikTok's feed is recycled and its view hierarchy differs between releases. Therefore this
 * controller scans the complete activity content tree instead of assuming that every control
 * is a descendant of one fixed action-rail container.
 */
public final class FeedActionVisibility {
    private static final String TAG = "UltraMod-FeedUI";

    private static final String[] ALL_TARGET_IDS = {
            "gf_", "gfb", "gfa",       // Like button and count
            "ex0", "er0", "eqz",       // Comment button and count
            "ie6", "id5", "id4",       // Favorite button and count
            "wjj", "wfq", "wfp",       // Share button and count
            "ifn",                    // Creator avatar
            "pss"                     // Music disc
    };

    private static final Map<View, Integer> HIDDEN_HERE = new WeakHashMap<>();
    private static final Map<View, LayoutListener> LISTENERS = new WeakHashMap<>();
    private static final Map<String, Integer> RESOURCE_IDS = new HashMap<>();

    private static WeakReference<Activity> activeActivity = new WeakReference<>(null);
    private static String lastDiagnostic = "";
    private static volatile boolean installed;
    private static volatile int lastTargetCount;
    private static volatile int lastHiddenCount;
    private static volatile int lastResolvedCount;

    private FeedActionVisibility() {
    }

    /** Called from MainActivity.onCreate; installation waits for the activity content to exist. */
    public static void install(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.getWindow() == null) return;
        activeActivity = new WeakReference<>(activity);
        activity.getWindow().getDecorView().post(() -> installNow(activity));
    }

    private static void installNow(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        View root = activity.findViewById(android.R.id.content);
        if (root == null) {
            Log.w(TAG, "Activity content root is not ready");
            return;
        }

        synchronized (LISTENERS) {
            LayoutListener listener = LISTENERS.get(root);
            if (listener == null) {
                listener = new LayoutListener(activity, root);
                LISTENERS.put(root, listener);
                ViewTreeObserver observer = root.getViewTreeObserver();
                if (observer.isAlive()) observer.addOnGlobalLayoutListener(listener);
            } else {
                listener.setActivity(activity);
            }
        }

        installed = true;
        activeActivity = new WeakReference<>(activity);
        apply(activity, root);
    }

    /** Short status shown in UltraMod settings to distinguish a missing hook from missing IDs. */
    public static String diagnosticSummary() {
        return "Контроллер: " + (installed ? "запущен" : "не запущен")
                + " · ID: " + lastResolvedCount + "/" + ALL_TARGET_IDS.length
                + " · элементы: " + lastTargetCount
                + " · скрыто: " + lastHiddenCount;
    }

    /** Refresh immediately after a setting changes. */
    public static void refresh() {
        Activity activity = activeActivity.get();
        if (activity == null || activity.isFinishing()) return;
        View root = activity.findViewById(android.R.id.content);
        if (root != null) root.post(() -> apply(activity, root));
    }

    private static void apply(Activity activity, View root) {
        if (activity == null || root == null || activity.isFinishing()) return;

        int[] counts = new int[2]; // [0] matched target views, [1] currently hidden views
        try {
            applyToTree(activity, root, counts);
            lastTargetCount = counts[0];
            lastHiddenCount = counts[1];
            lastResolvedCount = resolvedIdCount(activity);
            String diagnostic = "targets=" + counts[0] + ", hidden=" + counts[1]
                    + ", ids=" + lastResolvedCount;
            if (!diagnostic.equals(lastDiagnostic)) {
                lastDiagnostic = diagnostic;
                Log.d(TAG, diagnostic);
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "Could not apply feed visibility settings", error);
        }
    }

    private static void applyToTree(Activity activity, View view, int[] counts) {
        int id = view.getId();
        if (isTargetId(activity, id)) {
            counts[0]++;
            if (shouldHide(activity, id)) {
                hide(view);
                counts[1]++;
            } else {
                restore(view);
            }
        }

        // Walk every feed cell and every sibling branch. TikTok can keep adjacent/recycled
        // video cells in the same content tree, and the music disc may live outside the rail.
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyToTree(activity, group.getChildAt(i), counts);
            }
        }
    }

    private static boolean isTargetId(Activity activity, int viewId) {
        if (viewId == View.NO_ID || viewId == 0) return false;
        for (String name : ALL_TARGET_IDS) {
            if (viewId == resourceId(activity, name)) return true;
        }
        return false;
    }

    private static boolean shouldHide(Activity activity, int viewId) {
        if (Settings.HIDE_FEED_LIKES.get()
                && matches(activity, viewId, "gf_", "gfb", "gfa")) return true;
        if (Settings.HIDE_FEED_COMMENTS.get()
                && matches(activity, viewId, "ex0", "er0", "eqz")) return true;
        if (Settings.HIDE_FEED_FAVORITES.get()
                && matches(activity, viewId, "ie6", "id5", "id4")) return true;
        if (Settings.HIDE_FEED_SHARE.get()
                && matches(activity, viewId, "wjj", "wfq", "wfp")) return true;
        if (Settings.HIDE_FEED_AVATAR.get() && matches(activity, viewId, "ifn")) return true;
        return Settings.HIDE_FEED_MUSIC.get() && matches(activity, viewId, "pss");
    }

    private static boolean matches(Activity activity, int viewId, String... names) {
        for (String name : names) {
            int targetId = resourceId(activity, name);
            if (targetId != 0 && viewId == targetId) return true;
        }
        return false;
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

    private static void hide(View view) {
        if (!HIDDEN_HERE.containsKey(view)) {
            HIDDEN_HERE.put(view, view.getVisibility());
        }
        if (view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
    }

    private static void restore(View view) {
        Integer previous = HIDDEN_HERE.remove(view);
        if (previous != null && view.getVisibility() == View.GONE) {
            view.setVisibility(previous);
        }
    }

    private static final class LayoutListener implements ViewTreeObserver.OnGlobalLayoutListener {
        private final WeakReference<View> root;
        private WeakReference<Activity> activity;

        LayoutListener(Activity activity, View root) {
            this.activity = new WeakReference<>(activity);
            this.root = new WeakReference<>(root);
        }

        void setActivity(Activity value) {
            activity = new WeakReference<>(value);
        }

        @Override
        public void onGlobalLayout() {
            Activity currentActivity = activity.get();
            View currentRoot = root.get();
            if (currentActivity != null && currentRoot != null && !currentActivity.isFinishing()) {
                apply(currentActivity, currentRoot);
            }
        }
    }
}
