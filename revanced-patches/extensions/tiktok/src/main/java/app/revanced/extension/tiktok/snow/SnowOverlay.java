package app.revanced.extension.tiktok.snow;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

import app.revanced.extension.tiktok.settings.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.WeakHashMap;

/**
 * Lightweight, local-only snow effect.
 *
 * One Choreographer callback drives a bounded particle set. The transparent drawing
 * view is non-clickable so TikTok controls remain usable underneath it. Only the
 * small floating settings button accepts touches.
 */
public final class SnowOverlay {
    private static final String TAG = "UltraModSnowOverlay";
    private static final String BUTTON_TAG = "UltraModSnowButton";
    private static final WeakHashMap<Activity, FrameLayout> OVERLAYS = new WeakHashMap<>();
    private static final List<Activity> RESUMED = new ArrayList<>();
    private static boolean registered;

    private SnowOverlay() { }

    public static synchronized void initialize(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        if (!(appContext instanceof Application) || registered) return;
        Application application = (Application) appContext;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityResumed(Activity activity) {
                if (activity == null || isSettingsActivity(activity)) return;
                synchronized (SnowOverlay.class) {
                    if (!RESUMED.contains(activity)) RESUMED.add(activity);
                    attach(activity);
                }
            }
            @Override public void onActivityPaused(Activity activity) {
                synchronized (SnowOverlay.class) {
                    RESUMED.remove(activity);
                    remove(activity);
                }
            }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) {
                synchronized (SnowOverlay.class) {
                    RESUMED.remove(activity);
                    remove(activity);
                }
            }
        });
        registered = true;
        // The persisted switch is read again on every process start.
        refresh();
    }

    private static boolean isSettingsActivity(Activity activity) {
        return activity == null || activity.getClass().getName().equals(
                "com.bytedance.ies.ugc.aweme.commercialize.compliance.personalization.AdPersonalizationActivity");
    }

    /** Called after the UltraMod master switch changes. */
    public static synchronized void setFeatureEnabled(boolean enabled) {
        Settings.SNOW_FEATURE_ENABLED.save(enabled);
        refresh();
    }

    /** Reconcile the current activity overlays with the persisted settings. */
    public static synchronized void refresh() {
        for (Activity activity : new ArrayList<>(RESUMED)) {
            if (activity == null) continue;
            if (Settings.SNOW_FEATURE_ENABLED.get()) attach(activity);
            else remove(activity);
        }
    }

    private static void attach(Activity activity) {
        if (!Settings.SNOW_FEATURE_ENABLED.get() || activity == null || activity.isFinishing()) return;
        Window window = activity.getWindow();
        if (window == null) return;
        View decor = window.getDecorView();
        if (!(decor instanceof ViewGroup)) return;

        FrameLayout existing = OVERLAYS.get(activity);
        if (existing != null && existing.getParent() != null) {
            updateExisting(existing);
            return;
        }

        FrameLayout container = new FrameLayout(activity);
        container.setTag(TAG);
        container.setClipChildren(false);
        container.setClipToPadding(false);
        container.setClickable(false);
        container.setFocusable(false);

        SnowView snow = new SnowView(activity);
        snow.setTag(TAG);
        snow.setClickable(false);
        snow.setFocusable(false);
        snow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        container.addView(snow, new FrameLayout.LayoutParams(-1, -1));

        TextView button = new TextView(activity);
        button.setTag(BUTTON_TAG);
        button.setText("❄");
        button.setTextColor(Color.WHITE);
        button.setTextSize(20);
        button.setGravity(Gravity.CENTER);
        button.setElevation(dp(activity, 8));
        button.setContentDescription("Настройки снежного эффекта");
        button.setBackground(circleBackground());
        button.setOnClickListener(v -> showSettings(activity));
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
                dp(activity, 46), dp(activity, 46), Gravity.TOP | Gravity.START);
        buttonParams.topMargin = dp(activity, 138);
        buttonParams.leftMargin = dp(activity, 10);
        container.addView(button, buttonParams);

        FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(-1, -1);
        ((ViewGroup) decor).addView(container, overlayParams);
        OVERLAYS.put(activity, container);
    }

    private static void updateExisting(FrameLayout container) {
        View child = container.getChildAt(0);
        if (child instanceof SnowView) ((SnowView) child).refreshParticles();
        View button = container.findViewWithTag(BUTTON_TAG);
        if (button != null) button.setVisibility(View.VISIBLE);
    }

    private static void remove(Activity activity) {
        if (activity == null) return;
        FrameLayout container = OVERLAYS.remove(activity);
        if (container != null && container.getParent() instanceof ViewGroup) {
            ((ViewGroup) container.getParent()).removeView(container);
        }
    }

    private static GradientDrawable circleBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xE633253F);
        bg.setStroke( dpRaw(1), 0xFFD8B8FF);
        return bg;
    }

    private static int dpRaw(int value) { return value; }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static void showSettings(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0);

        Switch active = new Switch(activity);
        active.setText("Снег включён");
        active.setTextColor(Color.WHITE);
        active.setChecked(Settings.SNOW_ACTIVE.get());
        panel.addView(active, new LinearLayout.LayoutParams(-1, -2));

        TextView caption = new TextView(activity);
        caption.setText("Интенсивность");
        caption.setTextColor(0xFFBDAFCB);
        caption.setTextSize(12);
        LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(-1, -2);
        captionParams.topMargin = dp(activity, 16);
        panel.addView(caption, captionParams);

        RadioGroup modes = new RadioGroup(activity);
        modes.setOrientation(LinearLayout.VERTICAL);
        String[] labels = new String[]{"Лёгкий снег", "Обычный снег", "Плотный снег"};
        String[] values = new String[]{"light", "normal", "heavy"};
        int[] modeIds = new int[labels.length];
        int selected = modeIndex(Settings.SNOW_MODE.get());
        for (int i = 0; i < labels.length; i++) {
            RadioButton radio = new RadioButton(activity);
            modeIds[i] = View.generateViewId();
            radio.setId(modeIds[i]);
            radio.setText(labels[i]);
            radio.setTextColor(Color.WHITE);
            modes.addView(radio);
        }
        modes.check(modeIds[selected]);
        panel.addView(modes);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Снежный эффект")
                .setView(panel)
                .setPositiveButton("Сохранить", (d, which) -> {
                    Settings.SNOW_ACTIVE.save(active.isChecked());
                    int checkedId = modes.getCheckedRadioButtonId();
                    for (int i = 0; i < modeIds.length; i++) {
                        if (checkedId == modeIds[i]) {
                            Settings.SNOW_MODE.save(values[i]);
                            break;
                        }
                    }
                    refresh();
                })
                .setNegativeButton("Отмена", null)
                .create();
        dialog.show();
    }

    private static int modeIndex(String mode) {
        if ("light".equals(mode)) return 0;
        if ("heavy".equals(mode)) return 2;
        return 1;
    }

    private static int particleCount() {
        String mode = Settings.SNOW_MODE.get();
        if ("light".equals(mode)) return 16;
        if ("heavy".equals(mode)) return 42;
        return 28;
    }

    private static float speedMultiplier() {
        String mode = Settings.SNOW_MODE.get();
        if ("light".equals(mode)) return 0.72f;
        if ("heavy".equals(mode)) return 1.18f;
        return 0.92f;
    }

    private static final class Particle {
        float x, y, speed, size, sway, phase, endY, alpha;
    }

    private static final class SnowView extends View implements Choreographer.FrameCallback {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random = new Random();
        private final List<Particle> particles = new ArrayList<>();
        private long lastFrameNanos;
        private boolean running;

        SnowView(Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            paint.setColor(Color.WHITE);
            refreshParticles();
        }

        void refreshParticles() {
            int target = particleCount();
            while (particles.size() > target) particles.remove(particles.size() - 1);
            while (particles.size() < target) {
                Particle p = new Particle();
                particles.add(p);
                reset(p, true);
            }
            if (isAttachedToWindow()) {
                if (Settings.SNOW_FEATURE_ENABLED.get() && Settings.SNOW_ACTIVE.get()) start();
                else stop();
            }
            invalidate();
        }

        private void reset(Particle p, boolean distribute) {
            float width = Math.max(1, getWidth());
            float height = Math.max(1, getHeight());
            p.x = random.nextFloat() * width;
            p.y = distribute ? random.nextFloat() * height * 0.55f : -random.nextFloat() * height * 0.12f;
            p.speed = (28f + random.nextFloat() * 48f) * speedMultiplier();
            p.size = 1.2f + random.nextFloat() * 2.8f;
            p.sway = 5f + random.nextFloat() * 22f;
            p.phase = random.nextFloat() * 6.28318f;
            // Each flake fades at its own height; most stop before mid-screen.
            p.endY = height * (0.30f + random.nextFloat() * 0.29f);
            p.alpha = 0.35f + random.nextFloat() * 0.60f;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            start();
        }

        @Override protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        private void start() {
            if (running || !Settings.SNOW_FEATURE_ENABLED.get() || !Settings.SNOW_ACTIVE.get()) return;
            running = true;
            lastFrameNanos = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        private void stop() {
            if (!running) return;
            running = false;
            Choreographer.getInstance().removeFrameCallback(this);
        }

        @Override public void doFrame(long frameTimeNanos) {
            if (!running || !Settings.SNOW_FEATURE_ENABLED.get() || !Settings.SNOW_ACTIVE.get()) {
                stop();
                return;
            }
            float dt = lastFrameNanos == 0 ? 0.016f
                    : Math.min(0.05f, (frameTimeNanos - lastFrameNanos) / 1000000000f);
            lastFrameNanos = frameTimeNanos;
            float height = Math.max(1, getHeight());
            float width = Math.max(1, getWidth());
            for (Particle p : particles) {
                p.y += p.speed * dt;
                p.x += (float) Math.sin((p.y * 0.012f) + p.phase) * p.sway * dt;
                if (p.y >= p.endY) {
                    reset(p, false);
                    p.x = random.nextFloat() * width;
                } else if (p.y > p.endY * 0.82f) {
                    p.alpha = Math.max(0f, p.alpha - dt * 2.6f);
                }
                if (p.x < -8) p.x = width + 8;
                if (p.x > width + 8) p.x = -8;
            }
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!Settings.SNOW_FEATURE_ENABLED.get() || !Settings.SNOW_ACTIVE.get()) return;
            for (Particle p : particles) {
                if (p.alpha <= 0f) continue;
                paint.setAlpha(Math.min(230, Math.max(0, (int) (p.alpha * 210f))));
                if (p.size < 2.1f) {
                    canvas.drawCircle(p.x, p.y, p.size, paint);
                } else {
                    drawSnowflake(canvas, p);
                }
            }
        }

        private void drawSnowflake(Canvas canvas, Particle p) {
            float arm = p.size * 1.8f;
            canvas.save();
            canvas.translate(p.x, p.y);
            canvas.rotate((p.phase * 57.2958f) + p.y * 0.15f);
            paint.setStrokeWidth(Math.max(0.8f, p.size * 0.34f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 3; i++) {
                canvas.rotate(60f);
                canvas.drawLine(-arm, 0, arm, 0, paint);
                float branch = arm * 0.42f;
                canvas.drawLine(-branch, 0, -branch * 0.65f, -branch * 0.55f, paint);
                canvas.drawLine(-branch, 0, -branch * 0.65f, branch * 0.55f, paint);
                canvas.drawLine(branch, 0, branch * 0.65f, -branch * 0.55f, paint);
                canvas.drawLine(branch, 0, branch * 0.65f, branch * 0.55f, paint);
            }
            canvas.restore();
        }
    }
}
