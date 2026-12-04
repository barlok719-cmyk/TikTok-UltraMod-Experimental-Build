package app.revanced.extension.tiktok.feed;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import android.view.View;

import app.revanced.extension.tiktok.settings.Settings;

/**
 * Hides only TikTok's top feed-tab strip. The search control is a sibling and remains visible.
 * TikTok may re-layout the strip, so the visibility rule is reapplied after layout changes.
 */
public final class FeedTopPanelVisibility {
    private static final Set<View> HIDDEN_BY_MOD =
            Collections.newSetFromMap(new WeakHashMap<>());

    private FeedTopPanelVisibility() {
    }

    public static void install(View tabStrip) {
        if (tabStrip == null) return;

        View.OnLayoutChangeListener listener = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> update(view);
        tabStrip.addOnLayoutChangeListener(listener);
        tabStrip.post(() -> update(tabStrip));
    }

    private static void update(View tabStrip) {
        if (Settings.HIDE_FEED_TOP_PANEL.get()) {
            if (tabStrip.getVisibility() != View.GONE) {
                tabStrip.setVisibility(View.GONE);
                synchronized (HIDDEN_BY_MOD) {
                    HIDDEN_BY_MOD.add(tabStrip);
                }
            }
        } else {
            boolean hidden;
            synchronized (HIDDEN_BY_MOD) {
                hidden = HIDDEN_BY_MOD.remove(tabStrip);
            }
            if (hidden) tabStrip.setVisibility(View.VISIBLE);
        }
    }
}
