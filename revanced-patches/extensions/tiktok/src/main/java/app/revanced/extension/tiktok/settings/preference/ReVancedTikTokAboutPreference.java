package app.revanced.extension.tiktok.settings.preference;

import android.app.AlertDialog;
import android.content.Context;
import android.preference.Preference;
import android.view.View;

import app.revanced.extension.tiktok.Utils;

/**
 * About entry for the Tik-Tok Ultra Mod settings menu.
 */
@SuppressWarnings("deprecation")
public class ReVancedTikTokAboutPreference extends Preference {

    public static final String ULTRAMOD_VERSION = "1.2";

    public ReVancedTikTokAboutPreference(Context context) {
        super(context);

        setTitle("О Tik-Tok Ultra Mod");
        setSummary("Tik-Tok Ultra Mod · версия " + ULTRAMOD_VERSION);
    }

    @Override
    protected void onClick() {
        new AlertDialog.Builder(getContext())
                .setTitle("Tik-Tok Ultra Mod")
                .setMessage("Tik-Tok Ultra Mod — модифицированная версия TikTok с дополнительными возможностями и настройками."
                        + "\n\nВерсия UltraMod: " + ULTRAMOD_VERSION
                        + "\n\nTelegram: @ultratiktok")
                .setPositiveButton("Закрыть", null)
                .show();
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        Utils.setTitleAndSummaryColor(view);
    }
}
