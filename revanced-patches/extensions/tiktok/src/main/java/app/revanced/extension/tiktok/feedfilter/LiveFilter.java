package app.revanced.extension.tiktok.feedfilter;

import app.revanced.extension.tiktok.settings.Settings;
import com.ss.android.ugc.aweme.feed.model.Aweme;
import com.ss.android.ugc.aweme.feed.model.AwemeSaaSExtKt;

public class LiveFilter implements IFilter {
    @Override
    public boolean getEnabled() {
        return Settings.HIDE_LIVE.get();
    }

    @Override
    public boolean getFiltered(Aweme item) {
        if (item == null) return false;

        // 48.2.3 can attach a dedicated live-room card payload to an Aweme.
        // Do not rely only on the generic live classifier: the room-cell payload
        // is the concrete marker used by the feed model for LIVE recommendation cards.
        // TikTok 48.2.3 exposes it as Aweme.getRoomFeedCellStruct(); compile-time stub added.
        return AwemeSaaSExtKt.isLive(item)
                || item.isLiveReplay()
                || item.getRoomFeedCellStruct() != null;
    }
}
