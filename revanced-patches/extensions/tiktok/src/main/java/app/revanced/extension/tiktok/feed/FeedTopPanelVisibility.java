package app.revanced.extension.tiktok.feed;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import android.view.View;

import app.revanced.extension.tiktok.settings.Settings;

/**
 * Hides only TikTok's top feed-tab strip. The search control is a sibling and remains visible.
 * TikTok may re-layout the strip, so the visibility rule is reapplied after layout changes and
 * immediately when the user changes the setting.
 */
public final class FeedTopPanelVisibility {
    private static final Set<View> TARGETS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<View, Integer> ORIGINAL_VISIBILITY = new WeakHashMap<>();

    private FeedTopPanelVisibility() {
    }

    public static void install(View tabStrip) {
        if (tabStrip == null) return;
        boolean firstInstall;
        synchronized (TARGETS) {
            firstInstall = TARGETS.add(tabStrip);
        }
        if (!firstInstall) {
            update(tabStrip);
            return;
        }
        synchronized (ORIGINAL_VISIBILITY) {
            ORIGINAL_VISIBILITY.put(tabStrip, tabStrip.getVisibility());
        }

        View.OnLayoutChangeListener listener = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> update(view);
        tabStrip.addOnLayoutChangeListener(listener);
        tabStrip.post(() -> update(tabStrip));
    }

    /** Called when the setting changes, without waiting for another layout pass. */
    public static void refresh() {
        synchronized (TARGETS) {
            for (View tabStrip : TARGETS) {
                if (tabStrip != null) update(tabStrip);
            }
        }
    }

    private static void update(View tabStrip) {
        if (Settings.HIDE_FEED_TOP_PANEL.get()) {
            if (tabStrip.getVisibility() != View.GONE) {
                tabStrip.setVisibility(View.GONE);
            }
        } else {
            Integer original;
            synchronized (ORIGINAL_VISIBILITY) {
                original = ORIGINAL_VISIBILITY.get(tabStrip);
            }
            if (original != null && tabStrip.getVisibility() != original) {
                tabStrip.setVisibility(original);
            }
        }
    }
}
