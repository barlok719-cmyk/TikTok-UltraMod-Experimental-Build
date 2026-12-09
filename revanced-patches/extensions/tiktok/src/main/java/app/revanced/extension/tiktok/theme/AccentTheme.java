package app.revanced.extension.tiktok.theme;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;

import app.revanced.extension.tiktok.settings.Settings;
import app.revanced.extension.shared.Utils;

/**
 * Applies the selected UltraMod accent to the TUX semantic attributes present in each TikTok
 * theme. Resource values are added beside TikTok's own palette items by AccentThemeResourcePatch.
 */
public final class AccentTheme {
    private static final String PREFIX = "ultramod_accent_pick_";
    private static final int TOKEN_COUNT = 14;

    private static volatile String cachedPreset;
    private static volatile int[] cachedValueAttributes;
    private static volatile int[] cachedTokenStyles;

    private AccentTheme() { }

    public static void apply(Activity activity) {
        apply((Context) activity);
    }

    public static void apply(Context context) {
        if (context == null) return;
        apply(context.getTheme());
    }

    public static void apply(Dialog dialog) {
        if (dialog == null) return;
        apply(dialog.getContext());
    }

    public static void apply(Resources.Theme theme) {
        if (theme == null) return;
        String selected = Settings.ACCENT_THEME.get();
        if (selected == null || "original".equals(selected)) return;
        if (!("purple".equals(selected) || "blue".equals(selected)
                || "green".equals(selected) || "orange".equals(selected)
                || "teal".equals(selected))) return;

        try {
            int[][] ids = lookup(theme.getResources(), selected);
            int[] valueAttributes = ids[0];
            int[] tokenStyles = ids[1];
            TypedValue value = new TypedValue();

            // Each current TUX palette style carries its own matching value attributes. Apply
            // only token styles whose value is present on this theme; this preserves TikTok's
            // light/dark/high-contrast palette choice instead of forcing one global palette.
            for (int i = 0; i < TOKEN_COUNT; i++) {
                if (valueAttributes[i] == 0 || tokenStyles[i] == 0) continue;
                if (theme.resolveAttribute(valueAttributes[i], value, false)) {
                    theme.applyStyle(tokenStyles[i], true);
                }
            }
        } catch (Throwable ignored) {
            // A missing optional theme resource must never prevent TikTok from rendering.
        }
    }

    private static int[][] lookup(Resources resources, String selected) {
        if (selected.equals(cachedPreset) && cachedValueAttributes != null && cachedTokenStyles != null) {
            return new int[][]{cachedValueAttributes, cachedTokenStyles};
        }

        Context context = Utils.getContext();
        String packageName = context == null
                ? "com.zhiliaoapp.musically" : context.getPackageName();
        int[] valueAttributes = new int[TOKEN_COUNT];
        int[] tokenStyles = new int[TOKEN_COUNT];

        for (int i = 0; i < TOKEN_COUNT; i++) {
            valueAttributes[i] = resources.getIdentifier(
                    PREFIX + selected + "_value_" + i, "attr", packageName);
            tokenStyles[i] = resources.getIdentifier(
                    PREFIX + selected + "_token_" + i, "style", packageName);
        }

        cachedValueAttributes = valueAttributes;
        cachedTokenStyles = tokenStyles;
        cachedPreset = selected;
        return new int[][]{valueAttributes, tokenStyles};
    }
}
