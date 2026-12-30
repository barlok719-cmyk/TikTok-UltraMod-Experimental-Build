package app.revanced.extension.tiktok.settings;

import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;

import app.revanced.extension.shared.settings.BaseSettings;
import app.revanced.extension.shared.settings.BooleanSetting;
import app.revanced.extension.shared.settings.FloatSetting;
import app.revanced.extension.shared.settings.StringSetting;

public class Settings extends BaseSettings {
    public static final BooleanSetting REMOVE_ADS = new BooleanSetting("remove_ads", TRUE, true);
    public static final BooleanSetting SKIP_ADS_AT_RENDER = new BooleanSetting("skip_ads_at_render", TRUE, true);
    public static final BooleanSetting HIDE_LIVE = new BooleanSetting("hide_live", FALSE, true);
    public static final BooleanSetting HIDE_SHOP = new BooleanSetting("hide_shop", FALSE, true);
    public static final BooleanSetting HIDE_STORY = new BooleanSetting("hide_story", FALSE, true);
    public static final BooleanSetting HIDE_IMAGE = new BooleanSetting("hide_image", FALSE, true);

    // Local-only feed blacklist. Entries are comma/newline separated and stored on-device.
    public static final StringSetting LOCAL_BLACKLIST_CREATORS = new StringSetting("local_blacklist_creators", "");
    public static final StringSetting LOCAL_BLACKLIST_HASHTAGS = new StringSetting("local_blacklist_hashtags", "");
    // One keyword group per line; alternatives within a group are separated by |.
    public static final StringSetting LOCAL_BLACKLIST_KEYWORDS = new StringSetting("local_blacklist_keywords", "");
    // Long-pressing the feed Share control opens local blacklist choices.
    public static final BooleanSetting LOCAL_BLACKLIST_SHARE_ACTION =
            new BooleanSetting("local_blacklist_share_action", TRUE);

    // Hides TikTok's top feed-tab strip; the search control remains separate.
    public static final BooleanSetting HIDE_FEED_TOP_PANEL = new BooleanSetting("hide_feed_top_panel", FALSE, true);

    // Individual controls in the feed's right-hand action rail.
    public static final BooleanSetting HIDE_FEED_LIKES = new BooleanSetting("hide_feed_likes", FALSE);
    public static final BooleanSetting HIDE_FEED_COMMENTS = new BooleanSetting("hide_feed_comments", FALSE);
    public static final BooleanSetting HIDE_FEED_FAVORITES = new BooleanSetting("hide_feed_favorites", FALSE);
    public static final BooleanSetting HIDE_FEED_SHARE = new BooleanSetting("hide_feed_share", FALSE);
    public static final BooleanSetting HIDE_FEED_AVATAR = new BooleanSetting("hide_feed_avatar", FALSE);
    public static final BooleanSetting HIDE_FEED_MUSIC = new BooleanSetting("hide_feed_music", FALSE);

    // Opt-in runtime UI inspector; local manual snapshots only.
    public static final BooleanSetting INSPECTOR_ENABLED = new BooleanSetting("inspector_enabled", FALSE);

    // Snow overlay master switch controls both the effect and its floating settings button.
    public static final BooleanSetting SNOW_FEATURE_ENABLED =
            new BooleanSetting("snow_feature_enabled", FALSE);
    public static final BooleanSetting SNOW_ACTIVE =
            new BooleanSetting("snow_active", TRUE);
    public static final StringSetting SNOW_MODE =
            new StringSetting("snow_mode", "normal");
    // Floating snow control is optional; normalized coordinates adapt to screen size.
    public static final BooleanSetting SNOW_BUTTON_VISIBLE =
            new BooleanSetting("snow_button_visible", FALSE);
    public static final FloatSetting SNOW_BUTTON_X =
            new FloatSetting("snow_button_x", 0.03f);
    public static final FloatSetting SNOW_BUTTON_Y =
            new FloatSetting("snow_button_y", 0.18f);

    public static final StringSetting DOWNLOAD_PATH = new StringSetting("down_path", "Pictures/TikTok");
    public static final BooleanSetting DOWNLOAD_WATERMARK = new BooleanSetting("down_watermark", TRUE);
    public static final BooleanSetting CLEAR_DISPLAY = new BooleanSetting("clear_display", FALSE);
    public static final FloatSetting REMEMBERED_SPEED = new FloatSetting("REMEMBERED_SPEED", 1.0f);
    public static final BooleanSetting SIM_SPOOF = new BooleanSetting("simspoof", TRUE, true);
    public static final StringSetting SIM_SPOOF_ISO = new StringSetting("simspoof_iso", "lv");
    public static final StringSetting SIMSPOOF_MCCMNC = new StringSetting("simspoof_mccmnc", "24701");
    public static final StringSetting SIMSPOOF_OP_NAME = new StringSetting("simspoof_op_name", "LMT");
}
