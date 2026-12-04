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

    // Individual controls in the feed's right-hand action rail.
    public static final BooleanSetting HIDE_FEED_LIKES = new BooleanSetting("hide_feed_likes", FALSE);
    public static final BooleanSetting HIDE_FEED_COMMENTS = new BooleanSetting("hide_feed_comments", FALSE);
    public static final BooleanSetting HIDE_FEED_FAVORITES = new BooleanSetting("hide_feed_favorites", FALSE);
    public static final BooleanSetting HIDE_FEED_SHARE = new BooleanSetting("hide_feed_share", FALSE);
    public static final BooleanSetting HIDE_FEED_AVATAR = new BooleanSetting("hide_feed_avatar", FALSE);
    public static final BooleanSetting HIDE_FEED_MUSIC = new BooleanSetting("hide_feed_music", FALSE);

    // Independent feed action offsets, stored in dp and applied at runtime.
    public static final FloatSetting FEED_LIKE_X = new FloatSetting("feed_like_x", 0f);
    public static final FloatSetting FEED_LIKE_Y = new FloatSetting("feed_like_y", 0f);
    public static final FloatSetting FEED_COMMENT_X = new FloatSetting("feed_comment_x", 0f);
    public static final FloatSetting FEED_COMMENT_Y = new FloatSetting("feed_comment_y", 0f);
    public static final FloatSetting FEED_FAVORITE_X = new FloatSetting("feed_favorite_x", 0f);
    public static final FloatSetting FEED_FAVORITE_Y = new FloatSetting("feed_favorite_y", 0f);
    public static final FloatSetting FEED_SHARE_X = new FloatSetting("feed_share_x", 0f);
    public static final FloatSetting FEED_SHARE_Y = new FloatSetting("feed_share_y", 0f);
    public static final StringSetting DOWNLOAD_PATH = new StringSetting("down_path", "Pictures/TikTok");
    public static final BooleanSetting DOWNLOAD_WATERMARK = new BooleanSetting("down_watermark", TRUE);
    public static final BooleanSetting CLEAR_DISPLAY = new BooleanSetting("clear_display", FALSE);
    public static final FloatSetting REMEMBERED_SPEED = new FloatSetting("REMEMBERED_SPEED", 1.0f);
    public static final BooleanSetting SIM_SPOOF = new BooleanSetting("simspoof", TRUE, true);
    public static final StringSetting SIM_SPOOF_ISO = new StringSetting("simspoof_iso", "lv");
    public static final StringSetting SIMSPOOF_MCCMNC = new StringSetting("simspoof_mccmnc", "24701");
    public static final StringSetting SIMSPOOF_OP_NAME = new StringSetting("simspoof_op_name", "LMT");
}
