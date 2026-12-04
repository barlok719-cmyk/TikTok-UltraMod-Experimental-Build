package app.revanced.extension.tiktok.feed;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;

import app.revanced.extension.tiktok.settings.Settings;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Component-scoped feed visibility controller for TikTok 48.1.2.
 * Targets are resolved below their owning component root because short
 * resource IDs can be reused by unrelated layouts.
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
    private static final Map<View, float[]> ORIGINAL_TRANSLATIONS = new WeakHashMap<>();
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

    /**
     * Called after TikTok's native favorite-state renderer. TikTok also routes
     * visibility changes through LX/05XF animation helpers, so the final
     * pre-draw guard below enforces the preference after those updates.
     */
    public static void onFavoriteStateChanged(View componentRoot) {
        register(componentRoot, FAVORITE, "iff");
    }

    public static void onShareViewCreated(View componentRoot) {
        // ggb is reused by the like layout; this lookup is component-scoped.
        register(componentRoot, SHARE, "ggb");
    }

    /** The component root is the complete author-avatar widget in both layout variants. */
    public static void onAvatarViewCreated(View componentRoot) {
        registerRoot(componentRoot, AVATAR);
    }

    /** psl is the root of the rotating music-cover/disc component. */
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
        View target = findByName(componentRoot, targetName);
        if (target == null) {
            updateDiagnostic(actionName(action) + ": контейнер " + targetName + " не найден");
            Log.w(TAG, actionName(action) + " target not found below component root");
            return;
        }

        registerTarget(target, action);
        updateDiagnostic(actionName(action) + ": компонент подключён");
    }

    private static void registerTarget(View target, int action) {
        synchronized (TARGETS) {
            TARGETS.put(target, action);
            // Capture TikTok's current state on each native bind. This is
            // important for recycled favorite components and their state flags.
            ORIGINAL_VISIBILITY.put(target, target.getVisibility());
            if (!ORIGINAL_TRANSLATIONS.containsKey(target)) {
                ORIGINAL_TRANSLATIONS.put(target, new float[]{target.getTranslationX(), target.getTranslationY()});
            }
        }

        applyPosition(target, action);
        if (action == FAVORITE) {
            ensureFavoriteGuard(target);
        }
        apply(target, action);
    }

    /**
     * TikTok's favorite renderer calls LX/05XF.LJ for the container and its
     * children. The helper can finish its visibility/animation work after pt()
     * returns. A pre-draw guard catches that final native write before pixels
     * are rendered, avoiding a visible one-frame flash.
     */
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
                if (target != null) {
                    int action = entry.getValue();
                    target.post(() -> {
                        apply(target, action);
                        applyPosition(target, action);
                    });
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
        if (isEnabled(action)) {
            // INVISIBLE removes pixels but retains the measured layout slot.
            // GONE caused TikTok to collapse the action column and shift peers.
            if (target.getVisibility() != View.INVISIBLE) {
                target.setVisibility(View.INVISIBLE);
            }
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

    private static void applyPosition(View target, int action) {
        float[] original;
        synchronized (ORIGINAL_TRANSLATIONS) {
            original = ORIGINAL_TRANSLATIONS.get(target);
        }
        if (original == null) return;

        float x = offsetX(action);
        float y = offsetY(action);
        float density = target.getResources().getDisplayMetrics().density;
        target.setTranslationX(original[0] + x * density);
        target.setTranslationY(original[1] + y * density);
    }

    private static float offsetX(int action) {
        switch (action) {
            case LIKE: return Settings.FEED_LIKE_X.get();
            case COMMENT: return Settings.FEED_COMMENT_X.get();
            case FAVORITE: return Settings.FEED_FAVORITE_X.get();
            case SHARE: return Settings.FEED_SHARE_X.get();
            default: return 0f;
        }
    }

    private static float offsetY(int action) {
        switch (action) {
            case LIKE: return Settings.FEED_LIKE_Y.get();
            case COMMENT: return Settings.FEED_COMMENT_Y.get();
            case FAVORITE: return Settings.FEED_FAVORITE_Y.get();
            case SHARE: return Settings.FEED_SHARE_Y.get();
            default: return 0f;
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
                if (target.getVisibility() != View.INVISIBLE) {
                    target.setVisibility(View.INVISIBLE);
                }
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
