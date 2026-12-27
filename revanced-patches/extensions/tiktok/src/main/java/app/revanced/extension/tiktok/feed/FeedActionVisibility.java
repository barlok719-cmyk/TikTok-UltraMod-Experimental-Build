package app.revanced.extension.tiktok.feed;

import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import app.revanced.extension.tiktok.settings.Settings;
import app.revanced.extension.tiktok.inspector.RuntimeInspector;
import app.revanced.extension.tiktok.feedfilter.LocalBlacklistShareAction;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Visibility-only controller for TikTok 48.2.3 feed action components.
 * Each hook receives the dedicated root view of its Assem component. Hiding that
 * root avoids brittle lookups of obfuscated child resource names that changed
 * between TikTok releases.
 */
public final class FeedActionVisibility {
    private static final String TAG = "UltraMod-FeedUI";
    // TikTok 48.3.3 RightAreaContainerAssem applies semantic tags using this keyed tag id.
    private static final int RIGHT_AREA_SEMANTIC_TAG_KEY = 0x7f0a1a4a;

    private static final int LIKE = 1;
    private static final int COMMENT = 2;
    private static final int FAVORITE = 3;
    private static final int SHARE = 4;
    private static final int AVATAR = 5;
    private static final int MUSIC = 6;

    private static final Map<View, Integer> TARGETS = new WeakHashMap<>();
    private static final Map<View, Integer> ORIGINAL_VISIBILITY = new WeakHashMap<>();
    private static final Map<View, FavoriteVisibilityGuard> FAVORITE_GUARDS = new WeakHashMap<>();
    private static final Map<View, CommentVisibilityGuard> COMMENT_GUARDS = new WeakHashMap<>();
    private static final Map<Integer, String> DIAGNOSTICS = new LinkedHashMap<>();
    private static volatile String COMMENT_HIERARCHY_DIAGNOSTIC = "Ожидается создание контейнера комментариев.";

    private FeedActionVisibility() { }

    public static void onLikeViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onLikeViewCreated", componentRoot);
        registerRoot(componentRoot, LIKE);
    }

    public static void onCommentViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onCommentViewCreated", componentRoot);
        registerRoot(componentRoot, COMMENT);
    }

    /**
     * TikTok 48.3.3 marks the comment action with the semantic tag "feed_comment".
     * Older working 48.1.x code did not hide the whole Assem root: it resolved the
     * nested "exo" action container and hid that inner view. Keep that proven
     * inner-container step after resolving the new 48.3.3 semantic anchor.
     */
    public static void onRightAreaViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onRightAreaViewCreated", componentRoot);
        if (componentRoot == null) {
            onCommentViewCreated(null);
            return;
        }

        // The patch calls this method immediately after TikTok executes
        // setTag(key, "feed_comment") in RightAreaContainerAssem.onViewCreated.
        // Resolve synchronously: View.post can remain queued when a recycled
        // Assem root is not attached, leaving the diagnostic and visibility stale.
        View semanticRoot = findTaggedDescendant(componentRoot, "feed_comment");
        if (semanticRoot == null) {
            COMMENT_HIERARCHY_DIAGNOSTIC = "feed_comment не найден сразу после setTag. Иерархия RightAreaContainerAssem:\n" + describeHierarchy(componentRoot);
            updateDiagnostic(COMMENT, "Комментарии: feed_comment не найден после setTag");
            onCommentViewCreated(null);
            return;
        }

        // Match the older working strategy: hide the nested action container,
        // not the whole right-side panel or an arbitrary semantic wrapper.
        View actionContainer = findByName(semanticRoot, "exo");
        COMMENT_HIERARCHY_DIAGNOSTIC = "feed_comment найден сразу после setTag. Semantic view и его родители/потомки:\n" + describeHierarchy(semanticRoot);
        if (actionContainer == null) {
            updateDiagnostic(COMMENT,
                    "Комментарии: feed_comment найден; вложенный exo отсутствует, используется semantic View");
            actionContainer = semanticRoot;
        } else {
            updateDiagnostic(COMMENT, "Комментарии: найден вложенный action container exo");
        }
        onCommentViewCreated(actionContainer);
    }

    /** Compact, user-visible runtime snapshot for the temporary 48.3.3 comment diagnosis. */
    private static String describeHierarchy(View root) {
        if (root == null) return "<null>";
        StringBuilder out = new StringBuilder();
        appendHierarchy(root, out, 0, new int[]{0});
        View parent = root.getParent() instanceof View ? (View) root.getParent() : null;
        int depth = 0;
        while (parent != null && depth++ < 3) {
            out.append("\\nPARENT ").append(describeView(parent));
            parent = parent.getParent() instanceof View ? (View) parent.getParent() : null;
        }
        return out.toString();
    }

    private static void appendHierarchy(View view, StringBuilder out, int depth, int[] count) {
        if (view == null || count[0] >= 70 || depth > 5) return;
        count[0]++;
        out.append("\\n").append(depth == 0 ? "ROOT " : "  ".repeat(depth))
                .append(describeView(view));
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount() && count[0] < 70; i++) {
                appendHierarchy(group.getChildAt(i), out, depth + 1, count);
            }
        }
    }

    private static String describeView(View view) {
        String id = view.getId() == View.NO_ID ? "NO_ID" : "0x" + Integer.toHexString(view.getId());
        String resource = "unknown";
        try {
            if (view.getId() != View.NO_ID) resource = view.getResources().getResourceEntryName(view.getId());
        } catch (Exception ignored) { }
        // Do not export arbitrary keyed-tag values; the diagnostic needs only structure.
        return view.getClass().getName() + " id=" + id + "/" + resource
                + " visibility=" + view.getVisibility()
                + " attached=" + view.isAttachedToWindow()
                + " children=" + (view instanceof ViewGroup ? ((ViewGroup) view).getChildCount() : 0);
    }

    private static View findTaggedDescendant(View root, String expectedTag) {
        if (root == null) return null;
        Object tag = root.getTag(RIGHT_AREA_SEMANTIC_TAG_KEY);
        if (expectedTag.equals(tag)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findTaggedDescendant(group.getChildAt(i), expectedTag);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Resolve the same nested action-container resource used by the working 48.1.x implementation. */
    private static View findByName(View root, String name) {
        if (root == null) return null;
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    /**
     * Called only from CommentServiceImpl.LJLIIIL after TikTok confirms that the
     * DefaultCommentPageContainerFragment is showing and resolves its k8j content view.
     * This is a narrow observation hook; it does not change panel behavior.
     */
    public static void onCommentPanelContentView(View panelContent) {
        RuntimeInspector.recordHook("comment-panel", "CommentServiceImpl", "LJLIIIL:k8j", panelContent);
    }

    public static void onFavoriteViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onFavoriteViewCreated", componentRoot);
        registerRoot(componentRoot, FAVORITE);
    }

    public static void onFavoriteStateChanged(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onFavoriteStateChanged", componentRoot);
        registerRoot(componentRoot, FAVORITE);
    }

    public static void onShareViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onShareViewCreated", componentRoot);
        registerRoot(componentRoot, SHARE);
        // Attach the accessibility hint to the semantic Share component itself.
        // The long-press interception remains in the independently verified callback.
        LocalBlacklistShareAction.install(componentRoot);
    }

    public static void onAvatarViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onAvatarViewCreated", componentRoot);
        registerRoot(componentRoot, AVATAR);
    }

    public static void onMusicViewCreated(View componentRoot) {
        RuntimeInspector.recordHook("feed-ui", "FeedActionVisibility", "onMusicViewCreated", componentRoot);
        registerRoot(componentRoot, MUSIC);
    }

    private static void registerRoot(View target, int action) {
        if (target == null) {
            updateDiagnostic(action, actionName(action) + ": корневой View не передан");
            Log.w(TAG, actionName(action) + " component root is null");
            return;
        }

        registerTarget(target, action);
        String message = actionName(action) + ": корневой компонент подключён (" +
                target.getClass().getName() +
                ", id=0x" + Integer.toHexString(target.getId()) +
                ", attached=" + target.isAttachedToWindow() +
                ", visibility=" + target.getVisibility() + ")";
        updateDiagnostic(action, message);
    }

    private static void registerTarget(View target, int action) {
        synchronized (TARGETS) {
            TARGETS.put(target, action);
            // Capture TikTok's original visibility only once. Favorite state callbacks
            // may re-register the same root after TikTok updates its native state.
            if (!ORIGINAL_VISIBILITY.containsKey(target)) {
                ORIGINAL_VISIBILITY.put(target, target.getVisibility());
            }
        }
        if (action == FAVORITE) ensureFavoriteGuard(target);
        if (action == COMMENT) ensureCommentGuard(target);
        apply(target, action);
    }

    private static void ensureCommentGuard(View target) {
        synchronized (COMMENT_GUARDS) {
            CommentVisibilityGuard guard = COMMENT_GUARDS.get(target);
            if (guard == null) {
                guard = new CommentVisibilityGuard(target);
                COMMENT_GUARDS.put(target, guard);
                target.addOnAttachStateChangeListener(guard);
            }
            guard.attach(target);
        }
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

    /** Per-component diagnostics written to Logcat; intentionally not displayed in settings. */
    public static String diagnosticSummary() {
        synchronized (DIAGNOSTICS) {
            StringBuilder result = new StringBuilder();
            for (String message : DIAGNOSTICS.values()) {
                if (result.length() > 0) result.append("\n");
                result.append(message);
            }
            if (result.length() == 0) result.append("Компонентные хуки ленты ожидают создания элементов");
            result.append("\\n\\nДиагностика комментариев 48.3.3:\\n").append(COMMENT_HIERARCHY_DIAGNOSTIC);
            return result.toString();
        }
    }

    private static void apply(View target, int action) {
        if (target == null) return;
        if (isEnabled(action)) {
            // INVISIBLE preserves the component's layout slot and prevents peer buttons shifting.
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

    private static void updateDiagnostic(int action, String message) {
        synchronized (DIAGNOSTICS) {
            DIAGNOSTICS.put(action, message);
        }
        Log.d(TAG, message);
    }

    /**
     * TikTok may finish binding the comment component after onViewCreated. Reapply the
     * comment setting before each draw, matching the proven favorite-state guard pattern.
     */
    private static final class CommentVisibilityGuard
            implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final WeakReference<View> targetRef;
        private ViewTreeObserver observedTree;

        CommentVisibilityGuard(View target) {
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
            if (isEnabled(COMMENT)) {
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
