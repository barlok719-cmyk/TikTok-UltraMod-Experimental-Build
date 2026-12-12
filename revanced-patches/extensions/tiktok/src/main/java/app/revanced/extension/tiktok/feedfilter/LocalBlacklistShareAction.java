package app.revanced.extension.tiktok.feedfilter;

import android.app.AlertDialog;
import android.os.Build;
import android.view.View;

import com.ss.android.ugc.aweme.feed.model.Aweme;

import app.revanced.extension.shared.Utils;
import app.revanced.extension.tiktok.settings.Settings;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Quick local-blacklist action attached to TikTok's Share control.
 * A normal tap still opens TikTok's native share sheet; a long press opens local block choices.
 */
public final class LocalBlacklistShareAction {
    private static final Set<View> INSTALLED =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile Aweme currentAweme;

    private LocalBlacklistShareAction() { }

    /** Updated by the current-player hook, not by prefetched cells. */
    public static void setCurrentAweme(Aweme aweme) {
        currentAweme = aweme;
    }

    /**
     * TikTok's internal Quick Share gate returns an integer mode.
     * Mode 0 disables the native long-press Quick Share path.
     */
    public static int overrideLongPressQuickShare(int originalMode) {
        return Settings.LOCAL_BLACKLIST_SHARE_ACTION.get() ? 0 : originalMode;
    }

    /**
     * Handles TikTok 48.1.3's actual Share hold path, which is driven by a delayed touch
     * runnable rather than the View.OnLongClickListener on the Share component.
     *
     * @return true when UltraMod consumed the hold and the native action must be skipped.
     */
    public static boolean handleShareLongPress(View shareRoot) {
        if (!Settings.LOCAL_BLACKLIST_SHARE_ACTION.get()) return false;
        handleLongPress(shareRoot);
        return true;
    }

    /** Adds an accessibility hint without replacing TikTok's native listeners. */
    public static void install(View shareView) {
        if (shareView == null) return;
        synchronized (INSTALLED) {
            if (!INSTALLED.add(shareView)) return;
        }
        CharSequence originalDescription = shareView.getContentDescription();
        String hint = "Удерживайте для добавления в ЧС";
        if (originalDescription == null || !originalDescription.toString().contains(hint)) {
            shareView.setContentDescription(originalDescription == null
                    ? hint : originalDescription + ". " + hint);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            shareView.setTooltipText("Удерживайте, чтобы добавить автора или хештеги в ЧС");
        }
    }

    /**
     * Called only for listeners assigned inside TikTok's VideoShareAssem.onViewCreated.
     * That owner is the semantic Share component, so checking the receiver's resource name
     * is both unnecessary and brittle: TikTok may assign the listener to an inner wrapper.
     *
     * A handled long press must return true even if the current Aweme is temporarily unavailable.
     * Returning false here lets Android/TikTok treat the release as an ordinary click, which
     * opens the native share sheet after Quick Share itself has been gated off.
     */
    public static View.OnLongClickListener wrapLongClickListener(
            View button, View.OnLongClickListener original) {
        if (button == null) return original;
        button.setLongClickable(true);
        return view -> {
            if (handleShareLongPress(view)) return true;
            return original != null && original.onLongClick(view);
        };
    }

    private static void handleLongPress(View view) {
        if (view == null) {
            Utils.showToastShort("Не удалось определить кнопку Share");
            return;
        }
        Aweme item = currentAweme;
        if (item == null) {
            Utils.showToastShort("Не удалось определить текущее видео");
            return;
        }

        new AlertDialog.Builder(view.getContext())
                .setTitle("Добавить в чёрный список")
                .setItems(new CharSequence[] {
                        "Заблокировать автора",
                        "Заблокировать все хештеги",
                        "Автор и все хештеги"
                }, (dialog, which) -> {
                    if (which == 0) {
                        LocalBlacklistFilter.addFromVideo(item, true, false);
                    } else if (which == 1) {
                        LocalBlacklistFilter.addFromVideo(item, false, true);
                    } else if (which == 2) {
                        LocalBlacklistFilter.addFromVideo(item, true, true);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
