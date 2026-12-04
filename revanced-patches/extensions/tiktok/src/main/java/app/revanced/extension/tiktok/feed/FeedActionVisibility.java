package app.revanced.extension.tiktok.feed;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.view.Gravity;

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
        // The resource-ID child proves that this is the expected component layout,
        // but TikTok may attach its click listener to the component root. Control
        // the complete component so hiding also removes its hit area and moving
        // it moves the clickable bounds together with the icon and count.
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

        registerTarget(componentRoot, action);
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


    public static void openPositionEditor(Context context) {
        Map<Integer, View> attached = new java.util.HashMap<>();
        ViewGroup decor = null;
        synchronized (TARGETS) {
            for (Map.Entry<View, Integer> entry : TARGETS.entrySet()) {
                View target = entry.getKey();
                int action = entry.getValue();
                if (target == null || action < LIKE || action > SHARE || !target.isAttachedToWindow()) continue;
                if (!attached.containsKey(action)) attached.put(action, target);
                if (decor == null && target.getRootView() instanceof ViewGroup) decor = (ViewGroup) target.getRootView();
            }
        }
        if (decor == null || attached.isEmpty()) {
            Toast.makeText(context, "Откройте редактор во время просмотра видео в основной ленте.", Toast.LENGTH_LONG).show();
            return;
        }
        new PositionEditorSession(context, decor, attached).show();
    }

    private static final class PositionEditorSession {
        private final Context context;
        private final ViewGroup decor;
        private final FrameLayout overlay;
        private final Map<Integer, DragHandle> handles = new java.util.HashMap<>();
        private final Map<Integer, float[]> pending = new java.util.HashMap<>();
        private boolean closed;

        PositionEditorSession(Context context, ViewGroup decor, Map<Integer, View> targets) {
            this.context = context;
            this.decor = decor;
            overlay = new FrameLayout(context);
            overlay.setBackgroundColor(0x77000000);
            overlay.setClickable(true);
            TextView heading = label("РАСПОЛОЖЕНИЕ КНОПОК", 16, Color.WHITE, true);
            heading.setGravity(Gravity.CENTER);
            heading.setBackgroundColor(0xEE211A2D);
            overlay.addView(heading, new FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP));
            TextView hint = label("Перетаскивай кнопки в нужное место", 12, Color.WHITE, false);
            hint.setGravity(Gravity.CENTER);
            hint.setBackgroundColor(0xCC211A2D);
            FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(-1, dp(38), Gravity.TOP);
            hintParams.topMargin = dp(52);
            overlay.addView(hint, hintParams);
            LinearLayout controls = new LinearLayout(context);
            controls.setGravity(Gravity.CENTER);
            controls.setPadding(dp(8), dp(8), dp(8), dp(8));
            controls.setBackgroundColor(0xF21B1725);
            addControl(controls, "Сбросить", this::resetAll);
            addControl(controls, "Отмена", this::cancel);
            addControl(controls, "Сохранить", this::save);
            overlay.addView(controls, new FrameLayout.LayoutParams(-1, dp(62), Gravity.BOTTOM));
            for (Map.Entry<Integer, View> entry : targets.entrySet()) {
                int action = entry.getKey();
                View target = entry.getValue();
                float[] base;
                synchronized (ORIGINAL_TRANSLATIONS) {
                    float[] saved = ORIGINAL_TRANSLATIONS.get(target);
                    base = saved == null ? new float[]{target.getTranslationX(), target.getTranslationY()} : saved.clone();
                }
                pending.put(action, new float[]{offsetX(action), offsetY(action)});
                DragHandle handle = new DragHandle(action, target, base);
                handles.put(action, handle);
                overlay.addView(handle.view, new FrameLayout.LayoutParams(dp(112), dp(48)));
            }
        }

        void show() {
            decor.addView(overlay, new ViewGroup.LayoutParams(-1, -1));
            overlay.post(() -> {
                int[] overlayLoc = new int[2];
                overlay.getLocationOnScreen(overlayLoc);
                for (DragHandle handle : handles.values()) {
                    int[] targetLoc = new int[2];
                    handle.target.getLocationOnScreen(targetLoc);
                    handle.initialX = clamp(targetLoc[0] - overlayLoc[0] + handle.target.getWidth() / 2f - dp(56), 0, Math.max(0, overlay.getWidth() - dp(112)));
                    handle.initialY = clamp(targetLoc[1] - overlayLoc[1] + handle.target.getHeight() / 2f - dp(24), dp(92), Math.max(dp(92), overlay.getHeight() - dp(130)));
                    handle.view.setX(handle.initialX);
                    handle.view.setY(handle.initialY);
                }
            });
        }

        private void addControl(LinearLayout row, String title, Runnable action) {
            TextView button = label(title, 12, Color.WHITE, true);
            button.setGravity(Gravity.CENTER);
            button.setBackground(roundRect(0xFF49365F, dp(12)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
            params.leftMargin = dp(4); params.rightMargin = dp(4);
            row.addView(button, params);
            button.setOnClickListener(v -> action.run());
        }

        private TextView label(String value, int size, int color, boolean bold) {
            TextView view = new TextView(context);
            view.setText(value); view.setTextSize(size); view.setTextColor(color);
            view.setTypeface(android.graphics.Typeface.DEFAULT, bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            view.setIncludeFontPadding(true);
            return view;
        }

        private GradientDrawable roundRect(int color, int radius) {
            GradientDrawable drawable = new GradientDrawable();
            drawable.setColor(color); drawable.setCornerRadius(radius); drawable.setStroke(dp(1), 0xFFD4B2FF);
            return drawable;
        }

        private int dp(int value) { return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f); }
        private float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }

        private final class DragHandle {
            final int action;
            final View target;
            final float[] base;
            final TextView view;
            float initialX, initialY, downX, downY, viewX, viewY, translationX, translationY;

            DragHandle(int action, View target, float[] base) {
                this.action = action; this.target = target; this.base = base;
                view = label("⠿  " + actionName(action), 13, Color.WHITE, true);
                view.setGravity(Gravity.CENTER);
                view.setBackground(roundRect(0xEE7445A8, dp(14)));
                view.setElevation(dp(12));
                view.setOnTouchListener((v, event) -> {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = event.getRawX(); downY = event.getRawY();
                            viewX = view.getX(); viewY = view.getY();
                            translationX = target.getTranslationX(); translationY = target.getTranslationY();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                            view.setX(clamp(viewX + dx, 0, Math.max(0, overlay.getWidth() - dp(112))));
                            view.setY(clamp(viewY + dy, dp(92), Math.max(dp(92), overlay.getHeight() - dp(130))));
                            target.setTranslationX(translationX + dx);
                            target.setTranslationY(translationY + dy);
                            float density = context.getResources().getDisplayMetrics().density;
                            pending.put(action, new float[]{(target.getTranslationX() - base[0]) / density, (target.getTranslationY() - base[1]) / density});
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            return true;
                        default: return true;
                    }
                });
            }
        }

        private void resetAll() {
            for (DragHandle handle : handles.values()) {
                handle.target.setTranslationX(handle.base[0]); handle.target.setTranslationY(handle.base[1]);
                handle.view.setX(handle.initialX); handle.view.setY(handle.initialY);
                pending.put(handle.action, new float[]{0f, 0f});
            }
        }

        private void save() {
            for (Map.Entry<Integer, float[]> entry : pending.entrySet()) saveOffsets(entry.getKey(), entry.getValue()[0], entry.getValue()[1]);
            close(); refresh();
            Toast.makeText(context, "Положение кнопок сохранено", Toast.LENGTH_SHORT).show();
        }

        private void cancel() { close(); refresh(); }
        private void close() { if (!closed) { closed = true; decor.removeView(overlay); } }
    }

    private static void saveOffsets(int action, float x, float y) {
        switch (action) {
            case LIKE: Settings.FEED_LIKE_X.save(x); Settings.FEED_LIKE_Y.save(y); break;
            case COMMENT: Settings.FEED_COMMENT_X.save(x); Settings.FEED_COMMENT_Y.save(y); break;
            case FAVORITE: Settings.FEED_FAVORITE_X.save(x); Settings.FEED_FAVORITE_Y.save(y); break;
            case SHARE: Settings.FEED_SHARE_X.save(x); Settings.FEED_SHARE_Y.save(y); break;
            default: break;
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
