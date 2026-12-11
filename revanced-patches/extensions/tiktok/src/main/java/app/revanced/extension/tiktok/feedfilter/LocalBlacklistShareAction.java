package app.revanced.extension.tiktok.feedfilter;

import android.app.AlertDialog;
import android.os.Build;
import android.view.View;

import com.ss.android.ugc.aweme.feed.model.Aweme;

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

    /** Called for the verified Share action view after TikTok creates its component. */
    public static void install(View shareView) {
        if (shareView == null) return;
        synchronized (INSTALLED) {
            if (!INSTALLED.add(shareView)) return;
        }
        shareView.setLongClickable(true);
        CharSequence originalDescription = shareView.getContentDescription();
        String hint = "Удерживайте для добавления в ЧС";
        if (originalDescription == null || !originalDescription.toString().contains(hint)) {
            shareView.setContentDescription(originalDescription == null
                    ? hint : originalDescription + ". " + hint);
        }
        shareView.setOnLongClickListener(view -> {
            if (!Settings.LOCAL_BLACKLIST_SHARE_ACTION.get()) return false;
            Aweme item = currentAweme;
            if (item == null) return false;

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
            return true;
        });
        if (Build.VERSION.SDK_INT >= 26) {
            shareView.setTooltipText("Удерживайте, чтобы добавить автора или хештеги в ЧС");
        }
    }
}
