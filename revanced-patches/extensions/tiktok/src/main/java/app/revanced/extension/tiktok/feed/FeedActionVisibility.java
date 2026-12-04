package app.revanced.extension.tiktok.feed;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;

import app.revanced.extension.tiktok.settings.Settings;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * TikTok 48.1.2 component-scoped feed action visibility controller.
 *
 * Each entry point receives the root passed to the corresponding TikTok
 * component's onViewCreated(View). IDs are resolved only below that root,
 * because some resource names (notably ggb) are reused by different layouts.
 */
public final class FeedActionVisibility {
    private static final String TAG = "UltraMod-FeedUI";

    private static final int LIKE = 1;
    private static final int COMMENT = 2;
    private static final int FAVORITE = 3;
    private static final int SHARE = 4;

    private static final Map<View, Integer> TARGETS = new WeakHashMap<>();
    private static final Map<View, Integer> ORIGINAL_VISIBILITY = new WeakHashMap<>();

    private static volatile String lastDiagnostic =
            "Компонентные хуки ленты ожидают создания элементов";

    private FeedActionVisibility() { }

    public static void onLikeViewCreated(View componentRoot) {
        register(componentRoot, LIKE, "ggb");
    }

    public static void onCommentViewCreated(View componentRoot) {
        register(componentRoot, COMMENT, "exo");
    }

    public static void onFavoriteViewCreated(View componentRoot) {
        register(componentRoot, FAVORITE, "iff");
    }

    public static void onShareViewCreated(View componentRoot) {
        // ggb is reused by the like layout; this lookup is scoped to VideoShareAssem.
        register(componentRoot, SHARE, "ggb");
    }

    private static void register(View componentRoot, int action, String targetName) {
        if (componentRoot == null) return;
        View target = findByName(componentRoot, targetName);
        if (target == null) {
            updateDiagnostic(actionName(action) + ": контейнер " + targetName + " не найден");
            Log.w(TAG, actionName(action) + " target not found below component root");
            return;
        }

        synchronized (TARGETS) {
            if (!ORIGINAL_VISIBILITY.containsKey(target)) {
                ORIGINAL_VISIBILITY.put(target, target.getVisibility());
            }
            TARGETS.put(target, action);
        }
        apply(target, action);
        updateDiagnostic(actionName(action) + ": компонент подключён");
    }

    /** Called by existing settings toggles after the user changes a switch. */
    public static void refresh() {
        synchronized (TARGETS) {
            for (Map.Entry<View, Integer> entry : TARGETS.entrySet()) {
                View target = entry.getKey();
                if (target != null) {
                    int action = entry.getValue();
                    target.post(() -> apply(target, action));
                }
            }
        }
    }

    /** Status displayed in UltraMod settings. */
    public static String diagnosticSummary() {
        return lastDiagnostic;
    }

    private static void apply(View target, int action) {
        if (target == null) return;
        boolean hide = isEnabled(action);
        if (hide) {
            target.setVisibility(View.GONE);
            return;
        }

        Integer original;
        synchronized (TARGETS) {
            original = ORIGINAL_VISIBILITY.get(target);
        }
        if (original != null) target.setVisibility(original);
    }

    private static boolean isEnabled(int action) {
        switch (action) {
            case LIKE: return Settings.HIDE_FEED_LIKES.get();
            case COMMENT: return Settings.HIDE_FEED_COMMENTS.get();
            case FAVORITE: return Settings.HIDE_FEED_FAVORITES.get();
            case SHARE: return Settings.HIDE_FEED_SHARE.get();
            default: return false;
        }
    }

    private static View findByName(View root, String name) {
        Context context = root.getContext();
        try {
            Resources resources = context.getResources();
            int id = resources.getIdentifier(name, "id", context.getPackageName());
            return id == 0 ? null : root.findViewById(id);
        } catch (Resources.NotFoundException error) {
            Log.w(TAG, "Could not resolve component target " + name, error);
            return null;
        }
    }

    private static String actionName(int action) {
        switch (action) {
            case LIKE: return "Лайк";
            case COMMENT: return "Комментарии";
            case FAVORITE: return "Избранное";
            case SHARE: return "Поделиться";
            default: return "Неизвестное действие";
        }
    }

    private static void updateDiagnostic(String message) {
        lastDiagnostic = message;
        Log.d(TAG, message);
    }
}
