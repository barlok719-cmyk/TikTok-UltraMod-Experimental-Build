package app.revanced.extension.tiktok.feedfilter;

import app.revanced.extension.shared.Utils;
import app.revanced.extension.tiktok.settings.Settings;
import com.ss.android.ugc.aweme.feed.model.Aweme;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local-only feed blacklist.
 *
 * Hashtags are exact, case-sensitive TikTok tags. Creator identifiers are case-insensitive.
 * Keyword groups are newline-separated; alternatives inside a group are separated by '|'.
 */
public final class LocalBlacklistFilter implements IFilter {
    private static final Pattern HASHTAG =
            Pattern.compile("#[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}_]*");
    private static final Pattern KEYWORD_SEPARATOR = Pattern.compile("[|]");

    @Override
    public boolean getEnabled() {
        return !creatorTokens(Settings.LOCAL_BLACKLIST_CREATORS.get()).isEmpty()
                || !exactTokens(Settings.LOCAL_BLACKLIST_HASHTAGS.get()).isEmpty()
                || !keywordGroups(Settings.LOCAL_BLACKLIST_KEYWORDS.get()).isEmpty();
    }

    @Override
    public boolean getFiltered(Aweme item) {
        if (item == null) return false;

        Set<String> creators = creatorTokens(Settings.LOCAL_BLACKLIST_CREATORS.get());
        if (!creators.isEmpty() && matchesCreator(item, creators)) return true;

        Set<String> hashtags = exactTokens(Settings.LOCAL_BLACKLIST_HASHTAGS.get());
        Set<String> videoHashtags = hashtags(item);
        for (String tag : videoHashtags) {
            if (hashtags.contains(tag)) return true;
        }

        Set<String> keywords = keywordGroups(Settings.LOCAL_BLACKLIST_KEYWORDS.get());
        if (keywords.isEmpty()) return false;
        String caption = string(item, "getDesc", "desc");
        if (caption != null && matchesKeywordGroups(caption, keywords)) return true;
        for (String tag : videoHashtags) {
            if (matchesKeywordGroups(tag, keywords)) return true;
        }
        return false;
    }

    /** Adds the selected parts of the current video. Repeated values are silently ignored. */
    public static void addFromVideo(Aweme item, boolean addCreator, boolean addHashtags) {
        if (item == null) return;

        if (addCreator) {
            Object author = property(item, "getAuthor", "author");
            String uid = first(string(author, "getUid", "uid"),
                    string(item, "getAuthorUid", "authorUid"));
            String handle = string(author, "getUniqueId", "uniqueId");
            String secUid = string(author, "getSecUid", "secUid");
            String creator = uid != null ? uid : (handle != null ? handle : secUid);
            if (creator != null) {
                appendUnique(Settings.LOCAL_BLACKLIST_CREATORS, creator, false);
            }
        }

        if (addHashtags) {
            for (String tag : hashtags(item)) {
                appendUnique(Settings.LOCAL_BLACKLIST_HASHTAGS, tag, true);
            }
        }

        Utils.showToastShort("Добавлено в ЧС");
    }

    /** Reads both caption tags and TikTok's parsed TextExtraStruct hashtag metadata. */
    private static Set<String> hashtags(Aweme item) {
        Set<String> result = new LinkedHashSet<>();
        String caption = string(item, "getDesc", "desc");
        if (caption != null) {
            Matcher matcher = HASHTAG.matcher(caption);
            while (matcher.find()) result.add(matcher.group());
        }

        Object extras = property(item, "getTextExtra", "textExtra");
        if (extras instanceof Iterable) {
            for (Object extra : (Iterable<?>) extras) addMetadataHashtag(result, extra);
        } else if (extras != null && extras.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(extras);
            for (int i = 0; i < length; i++) {
                addMetadataHashtag(result, java.lang.reflect.Array.get(extras, i));
            }
        }
        return result;
    }

    private static void addMetadataHashtag(Set<String> result, Object extra) {
        // TikTok's TextExtraStruct has changed its exposed accessor names between builds.
        // Read the known hashtag-name variants, but never treat arbitrary text as a tag.
        String name = first(
                string(extra, "getHashTagName", "hashTagName"),
                first(
                        string(extra, "getHashtagName", "hashtagName"),
                        string(extra, "getTagName", "tagName")
                )
        );
        if (name == null) return;
        String tag = name.startsWith("#") ? name : "#" + name;
        if (HASHTAG.matcher(tag).matches()) result.add(tag);
    }

    private static boolean matchesCreator(Aweme item, Set<String> blocked) {
        Object author = property(item, "getAuthor", "author");
        String uid = first(string(author, "getUid", "uid"),
                string(item, "getAuthorUid", "authorUid"));
        String secUid = string(author, "getSecUid", "secUid");
        String handle = string(author, "getUniqueId", "uniqueId");
        return containsCreator(blocked, uid) || containsCreator(blocked, secUid)
                || containsCreator(blocked, handle);
    }

    private static boolean containsCreator(Set<String> values, String value) {
        return value != null && values.contains(normalizeCreator(value));
    }

    private static Set<String> creatorTokens(String source) {
        Set<String> result = new HashSet<>();
        for (String entry : splitEntries(source)) {
            String normalized = normalizeCreator(entry);
            if (!normalized.isEmpty()) result.add(normalized);
        }
        return result;
    }

    /** Exact spelling is intentional: #News and #news are different TikTok tags. */
    private static Set<String> exactTokens(String source) {
        Set<String> result = new HashSet<>();
        for (String entry : splitEntries(source)) {
            String tag = entry.trim();
            if (!tag.isEmpty()) result.add(tag);
        }
        return result;
    }

    private static String[] splitEntries(String source) {
        return source == null || source.trim().isEmpty()
                ? new String[0] : source.split("[,\\n\\r]+");
    }

    private static String normalizeCreator(String value) {
        if (value == null) return "";
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("@")) normalized = normalized.substring(1);
        return normalized;
    }

    private static Set<String> keywordGroups(String source) {
        Set<String> result = new LinkedHashSet<>();
        if (source == null || source.trim().isEmpty()) return result;
        for (String line : source.split("[\\n\\r]+")) {
            StringBuilder group = new StringBuilder();
            for (String part : KEYWORD_SEPARATOR.split(line)) {
                String term = part.trim();
                if (term.isEmpty()) continue;
                String normalized = term.toLowerCase(Locale.ROOT);
                if (group.length() > 0) group.append('|');
                group.append(normalized);
            }
            if (group.length() > 0) result.add(group.toString());
        }
        return result;
    }

    private static boolean matchesKeywordGroups(String caption, Set<String> groups) {
        for (String group : groups) {
            for (String term : group.split("[|]")) {
                if (term.isEmpty()) continue;
                boolean russianWord = term.length() >= 4 && term.matches("(?iu).*[а-яё].*");
                // Use common Russian case/number endings, not any arbitrary suffix:
                // this catches forms such as Путин/Путину and кирпич/кирпичами without
                // treating unrelated derivatives like "кирпичный" as the same word.
                String ending = russianWord
                        ? "(?:а|я|у|ю|е|и|ы|ом|ем|ём|ой|ей|ым|им|ых|их|ыми|ими|ов|ев|ёв|ам|ям|ами|ями|ах|ях|ого|его|ому|ему|ью)?"
                        : "";
                // Include combining marks in word boundaries so decomposed Unicode
                // spellings are not split into artificial words. Russian endings cover common
                // grammatical forms (кирпич, кирпича, кирпичу, кирпичом, кирпичи).
                String expression = "(?iu)(?<![\\p{L}\\p{M}\\p{N}_])"
                        + Pattern.quote(term)
                        + ending
                        + "(?![\\p{L}\\p{M}\\p{N}_])";
                try {
                    if (Pattern.compile(expression).matcher(caption).find()) return true;
                } catch (RuntimeException ignored) {
                    // An invalid or unsupported expression must not break feed rendering.
                }
            }
        }
        return false;
    }

    private static void appendUnique(app.revanced.extension.shared.settings.StringSetting setting,
                                     String value, boolean caseSensitive) {
        if (value == null || value.trim().isEmpty()) return;
        String entry = value.trim();
        Set<String> seen = new HashSet<>();
        StringBuilder merged = new StringBuilder();
        for (String existing : splitEntries(setting.get())) {
            String candidate = existing.trim();
            if (candidate.isEmpty()) continue;
            String key = caseSensitive ? candidate : candidate.toLowerCase(Locale.ROOT);
            if (!seen.add(key)) continue;
            if (merged.length() > 0) merged.append(", ");
            merged.append(candidate);
        }
        String key = caseSensitive ? entry : entry.toLowerCase(Locale.ROOT);
        if (seen.add(key)) {
            if (merged.length() > 0) merged.append(", ");
            merged.append(entry);
        }
        setting.save(merged.toString());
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
