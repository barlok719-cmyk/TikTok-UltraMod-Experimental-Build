package app.revanced.extension.tiktok.feed;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import app.revanced.extension.tiktok.settings.Settings;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Hides selected controls in TikTok's main-feed action rail.
 *
 * Resource names are checked by the experimental workflow against the target APK before
 * this patch is applied. Only views inside the action-rail container are touched.
 */
public final class FeedActionVisibility {
    private static final String ACTION_RAIL_ID = "lkv";

    private static final Map<View, Integer> HIDDEN_HERE = new WeakHashMap<>();
    private static final Map<View, LayoutListener> LISTENERS = new WeakHashMap<>();
    private static final Map<String, Integer> RESOURCE_IDS = new HashMap<>();
    private static WeakReference<Activity> activeActivity = new WeakReference<>(null);

    private FeedActionVisibility() {
    }

    /** Called from MainActivity.onCreate. The decor view posts until TikTok has built its content. */
    public static void install(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.getWindow() == null) return;
        activeActivity = new WeakReference<>(activity);
        View decor = activity.getWindow().getDecorView();
        decor.post(() -> installNow(activity));
    }

    private static void installNow(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        View root = activity.findViewById(android.R.id.content);
        if (root == null) return;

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

        activeActivity = new WeakReference<>(activity);
        apply(activity, root);
    }

    /** Called by the settings screen so a switch takes effect without waiting for another video. */
    public static void refresh() {
        Activity activity = activeActivity.get();
        if (activity == null || activity.isFinishing()) return;
        View root = activity.findViewById(android.R.id.content);
        if (root != null) apply(activity, root);
    }

    private static void apply(Activity activity, View root) {
        try {
            int railId = resourceId(activity, ACTION_RAIL_ID);
            if (railId == 0) return;
            findActionRails(activity, root, railId);
        } catch (Throwable ignored) {
            // A cosmetic preference must never take down the TikTok activity.
        }
    }

    private static void findActionRails(Activity activity, View view, int railId) {
        if (view.getId() == railId) {
            processActionRail(activity, view, true);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                findActionRails(activity, group.getChildAt(i), railId);
            }
        }
    }

    /**
     * Walks the rail bottom-up. Empty wrappers are collapsed so hidden buttons do not leave
     * unnecessary gaps; the rail itself is kept in place.
     */
    private static boolean processActionRail(Activity activity, View view, boolean railRoot) {
        if (shouldHide(activity, view.getId())) {
            hide(view);
            return false;
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            boolean hasVisibleChild = false;
            for (int i = 0; i < count; i++) {
                hasVisibleChild |= processActionRail(activity, group.getChildAt(i), false);
            }
            if (!railRoot && count > 0 && !hasVisibleChild) {
                hide(view);
                return false;
            }
        }

        restore(view);
        return view.getVisibility() != View.GONE;
    }

    private static boolean shouldHide(Activity activity, int viewId) {
        if (viewId == 0 || viewId == View.NO_ID) return false;

        if (Settings.HIDE_FEED_LIKES.get()
                && matches(activity, viewId, "gf_", "gfb", "gfa")) return true;
        if (Settings.HIDE_FEED_COMMENTS.get()
                && matches(activity, viewId, "ex0", "er0", "eqz")) return true;
        if (Settings.HIDE_FEED_FAVORITES.get()
                && matches(activity, viewId, "ie6", "id5", "id4")) return true;
        if (Settings.HIDE_FEED_SHARE.get()
                && matches(activity, viewId, "wjj", "wfq", "wfp")) return true;
        if (Settings.HIDE_FEED_AVATAR.get()
                && matches(activity, viewId, "ifn")) return true;
        return Settings.HIDE_FEED_MUSIC.get() && matches(activity, viewId, "pss");
    }

    private static boolean matches(Activity activity, int viewId, String... names) {
        for (String name : names) {
            if (viewId == resourceId(activity, name)) return true;
        }
        return false;
    }

    private static int resourceId(Activity activity, String name) {
        String key = activity.getPackageName() + ":" + name;
        Integer cached = RESOURCE_IDS.get(key);
        if (cached != null) return cached;
        int resolved = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        RESOURCE_IDS.put(key, resolved);
        return resolved;
    }

    private static void hide(View view) {
        if (!HIDDEN_HERE.containsKey(view)) {
            HIDDEN_HERE.put(view, view.getVisibility());
        } else if (view.getVisibility() != View.GONE) {
            // TikTok may have rebound the view since the last layout pass.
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
