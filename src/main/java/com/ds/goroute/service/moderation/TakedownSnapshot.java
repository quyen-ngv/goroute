package com.ds.goroute.service.moderation;

import com.ds.goroute.utils.JsonUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the author sees of their own hidden content ({@code content_takedowns.content_snapshot},
 * V316): written when the content is taken down, because a removed check-in or a hidden image may
 * not be readable through the normal endpoints later.
 */
public final class TakedownSnapshot {

    /** Long enough for a caption or a comment; the full text stays in its own table. */
    static final int MAX_TEXT_LENGTH = 2000;

    private TakedownSnapshot() {
    }

    /** JSON {title, text, imageUrl}; blank parts are left out, all blank is {@code null}. */
    public static String of(String title, String text, String imageUrl) {
        Map<String, String> snapshot = new LinkedHashMap<>();
        put(snapshot, "title", title);
        put(snapshot, "text", text);
        put(snapshot, "imageUrl", imageUrl);
        return snapshot.isEmpty() ? null : JsonUtils.toJson(snapshot);
    }

    /**
     * What a flag already holds ({@code context_snapshot}): {"field", "text"} for text, with
     * field "title" for a title, and {"field": "image", "url"} for an image.
     */
    public static String fromFlagContext(String contextSnapshot) {
        if (contextSnapshot == null || contextSnapshot.isBlank()) {
            return null;
        }
        Map<?, ?> context = JsonUtils.fromJson(contextSnapshot, Map.class);
        if (context == null) {
            return null;
        }
        String text = string(context.get("text"));
        boolean isTitle = "title".equals(string(context.get("field")));
        return of(isTitle ? text : null, isTitle ? null : text, string(context.get("url")));
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private static void put(Map<String, String> snapshot, String key, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String trimmed = value.trim();
        snapshot.put(key, trimmed.length() > MAX_TEXT_LENGTH ? trimmed.substring(0, MAX_TEXT_LENGTH) : trimmed);
    }
}
