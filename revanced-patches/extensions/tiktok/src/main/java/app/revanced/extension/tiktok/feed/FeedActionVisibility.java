package app.revanced.extension.tiktok.feed;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;

import app.revanced.extension.tiktok.settings.Settings;
import app.revanced.extension.tiktok.feedfilter.LocalBlacklistShareAction;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Visibility-only controller for TikTok 48.1.3 feed action components.
 * Position editing and translation handling are intentionally not supported.
 */
public final class FeedActionVisibility {
    private static final String TAG = "UltraMod-FeedUI";

    private static final int LIKE = 1;
    private static final int COMMENT = 2;
    private static final int FAVORITE = 3;
    private static final int SHARE = 4;
    private static final int AVATAR = 5;
    private static final int MUSIC = 6;

    private static final Map<View, Integer> TARGETS = new WeakHashMap<>();
    private static final Map<View, Integer> ORIGINAL_VISIBILITY = new WeakHashMap<>();
    private static final Map<View, FavoriteVisibilityGuard> FAVORITE_GUARDS = new WeakHashMap<>();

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

    public static void onFavoriteStateChanged(View componentRoot) {
        register(componentRoot, FAVORITE, "iff");
    }

    public static void onShareViewCreated(View componentRoot) {
        if (componentRoot == null) return;
        register(componentRoot, SHARE, "ggb");
        LocalBlacklistShareAction.install(findByName(componentRoot, "ggb"));
    }

    public static void onAvatarViewCreated(View componentRoot) {
        registerRoot(componentRoot, AVATAR);
    }

    public static void onMusicViewCreated(View componentRoot) {
        register(componentRoot, MUSIC, "psl");
    }

    private static void registerRoot(View target, int action) {
        if (target == null) return;
        registerTarget(target, action);
        updateDiagnostic(actionName(action) + ": компонент подключён");
    }

    private static void register(View componentRoot, int action, String targetName) {
        if (componentRoot == null) return;
        View actionContainer = findByName(componentRoot, targetName);
        if (actionContainer == null) {
            updateDiagnostic(actionName(action) + ": контейнер " + targetName + " не найден");
            Log.w(TAG, actionName(action) + " target not found below component root");
            return;
        }
        // Hide the verified action container itself, not the Assem content root.
        // Some controls (notably comments) are nested inside an outer wrapper.
        registerTarget(actionContainer, action);
        updateDiagnostic(actionName(action) + ": контейнер " + targetName + " подключён");
    }

    private static void registerTarget(View target, int action) {
        synchronized (TARGETS) {
            TARGETS.put(target, action);
            // Keep TikTok's original visibility. Re-registration happens during native
            // favorite-state updates; capturing our own INVISIBLE state here would make
            // the action impossible to restore when the user switches hiding off.
            if (!ORIGINAL_VISIBILITY.containsKey(target)) {
                ORIGINAL_VISIBILITY.put(target, target.getVisibility());
            }
        }
        if (action == FAVORITE) ensureFavoriteGuard(target);
        apply(target, action);
    }

    private static void ensureFavoriteGuard(View target) {
        synchronized (FAVORITE_GUARDS) {
            FavoriteVisibilityGuard guard = FAVORITE_GUARDS.get(target);
            if (guard == null) {
                guard = new FavoriteVisibilityGuard(target);
                FAVORITE_GUARDS.put(target, guard);
                target.addOnAttachStateChangeListener(guard);
            }
            guard.attach(target);
        }
    }

    /** Called by settings switches after the user changes a visibility option. */
    public static void refresh() {
        synchronized (TARGETS) {
            for (Map.Entry<View, Integer> entry : TARGETS.entrySet()) {
                View target = entry.getKey();
                if (target != null) apply(target, entry.getValue());
            }
        }
    }

    /** Status displayed in UltraMod settings. */
    public static String diagnosticSummary() {
        return lastDiagnostic;
    }

    private static void apply(View target, int action) {
        if (target == null) return;
        if (isEnabled(action)) {
            // INVISIBLE keeps the original layout slot and prevents peer buttons shifting.
            if (target.getVisibility() != View.INVISIBLE) target.setVisibility(View.INVISIBLE);
            return;
        }
        restoreOriginalVisibility(target);
    }

    private static void restoreOriginalVisibility(View target) {
        Integer original;
        synchronized (TARGETS) {
            original = ORIGINAL_VISIBILITY.get(target);
        }
        if (original != null && target.getVisibility() != original) {
            target.setVisibility(original);
        }
    }

    private static boolean isEnabled(int action) {
        switch (action) {
            case LIKE: return Settings.HIDE_FEED_LIKES.get();
            case COMMENT: return Settings.HIDE_FEED_COMMENTS.get();
            case FAVORITE: return Settings.HIDE_FEED_FAVORITES.get();
            case SHARE: return Settings.HIDE_FEED_SHARE.get();
            case AVATAR: return Settings.HIDE_FEED_AVATAR.get();
            case MUSIC: return Settings.HIDE_FEED_MUSIC.get();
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
            case AVATAR: return "Аватар автора";
            case MUSIC: return "Музыкальный диск";
            default: return "Неизвестное действие";
        }
    }

    private static void updateDiagnostic(String message) {
        lastDiagnostic = message;
        Log.d(TAG, message);
    }

    private static final class FavoriteVisibilityGuard
            implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final WeakReference<View> targetRef;
        private ViewTreeObserver observedTree;

        FavoriteVisibilityGuard(View target) {
            targetRef = new WeakReference<>(target);
        }

        void attach(View target) {
            if (!target.isAttachedToWindow()) return;
            ViewTreeObserver tree = target.getViewTreeObserver();
            if (tree.isAlive() && tree != observedTree) {
                detachObserver();
                observedTree = tree;
                tree.addOnPreDrawListener(this);
            }
        }

        private void detachObserver() {
            if (observedTree != null && observedTree.isAlive()) {
                observedTree.removeOnPreDrawListener(this);
            }
            observedTree = null;
        }

        @Override
        public boolean onPreDraw() {
            View target = targetRef.get();
            if (target == null) {
                detachObserver();
                return true;
            }
            if (isEnabled(FAVORITE)) {
                if (target.getVisibility() != View.INVISIBLE) target.setVisibility(View.INVISIBLE);
            } else {
                restoreOriginalVisibility(target);
            }
            return true;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            attach(view);
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            detachObserver();
        }
    }
}
