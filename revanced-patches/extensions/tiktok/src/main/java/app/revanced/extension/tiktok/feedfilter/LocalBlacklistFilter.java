package app.revanced.extension.tiktok.feedfilter;

import app.revanced.extension.tiktok.settings.Settings;
import com.ss.android.ugc.aweme.feed.model.Aweme;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local-only creator and hashtag blacklist. Entries are stored as comma/newline separated
 * strings so they remain compatible with the extension's existing StringSetting persistence.
 * TikTok model access is reflective because Aweme's obfuscated model surface changes by release.
 */
public final class LocalBlacklistFilter implements IFilter {
    private static final Pattern HASHTAG =
            Pattern.compile("#[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}_]*");

    @Override
    public boolean getEnabled() {
        return !tokens(Settings.LOCAL_BLACKLIST_CREATORS.get()).isEmpty()
                || !tokens(Settings.LOCAL_BLACKLIST_HASHTAGS.get()).isEmpty();
    }

    @Override
    public boolean getFiltered(Aweme item) {
        if (item == null) return false;

        Set<String> creators = tokens(Settings.LOCAL_BLACKLIST_CREATORS.get());
        if (!creators.isEmpty() && matchesCreator(item, creators)) return true;

        Set<String> hashtags = tokens(Settings.LOCAL_BLACKLIST_HASHTAGS.get());
        if (hashtags.isEmpty()) return false;

        String caption = string(item, "getDesc", "desc");
        if (caption == null) return false;
        Matcher matcher = HASHTAG.matcher(caption);
        while (matcher.find()) {
            if (hashtags.contains(normalize(matcher.group()))) return true;
        }
        return false;
    }

    private static boolean matchesCreator(Aweme item, Set<String> blocked) {
        Object author = property(item, "getAuthor", "author");
        String uid = first(string(author, "getUid", "uid"), string(item, "getAuthorUid", "authorUid"));
        String secUid = string(author, "getSecUid", "secUid");
        String handle = string(author, "getUniqueId", "uniqueId");
        return contains(blocked, uid) || contains(blocked, secUid) || contains(blocked, handle);
    }

    private static boolean contains(Set<String> values, String value) {
        return value != null && values.contains(normalize(value));
    }

    private static Set<String> tokens(String source) {
        Set<String> result = new HashSet<>();
        if (source == null || source.trim().isEmpty()) return result;
        for (String entry : source.split("[,\\n\\r]+")) {
            String normalized = normalize(entry);
            if (!normalized.isEmpty()) result.add(normalized);
        }
        return result;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("@")) normalized = normalized.substring(1);
        return normalized;
    }

    private static String first(String left, String right) {
        return left == null || left.isEmpty() ? right : left;
    }

    private static Object property(Object target, String getter, String field) {
        Object value = invoke(target, getter);
        return value != null ? value : readField(target, field);
    }

    private static String string(Object target, String getter, String field) {
        Object value = property(target, getter, field);
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static Object invoke(Object target, String name) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object readField(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                // Try the parent class.
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
