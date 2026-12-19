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

        // TikTok 48.2.3 can mark a LIVE recommendation card with a dedicated
        // room-cell payload even when the generic LIVE classifier returns false.
        return AwemeSaaSExtKt.isLive(item)
                || item.isLiveReplay()
                || item.getRoomFeedCellStruct() != null;
    }
}
