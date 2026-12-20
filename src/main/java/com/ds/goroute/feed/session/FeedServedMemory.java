package com.ds.goroute.feed.session;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which posts each viewer was served lately, and how many times, in process memory. The app
 * reports a post as seen once per run of the app, and only after a second on screen
 * (feed_impressions), so on its own a refresh ranks the very posts the last one showed. The
 * ranking pushes a post down for each earlier ranking that served it (seen.servedFactor).
 *
 * <p>At most {@link #MAX_KEYS_PER_VIEWER} posts per viewer and {@link #MAX_VIEWERS} viewers
 * (about 70 KB each, so about 350 MB at the cap); a viewer is dropped two days after their last
 * page. A restart loses it: the first refresh after one may repeat posts once.
 */
@Component
public class FeedServedMemory {

    static final int MAX_KEYS_PER_VIEWER = 400;
    static final int MAX_VIEWERS = 5_000;

    private record Mark(int times, long lastServedMillis) {
    }

    private final Cache<UUID, Map<String, Mark>> byViewer = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofDays(2))
            .maximumSize(MAX_VIEWERS)
            .build();

    /** Records one page: each of {@code keys} ("TYPE:id") was served to {@code viewerId} once more. */
    public void served(UUID viewerId, Collection<String> keys) {
        if (viewerId == null || keys == null || keys.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, Mark> marks = byViewer.get(viewerId, id -> new ConcurrentHashMap<>());
        for (String key : keys) {
            marks.merge(key, new Mark(1, now), (known, ignored) -> new Mark(known.times() + 1, now));
        }
        if (marks.size() > MAX_KEYS_PER_VIEWER) {
            List<String> oldestFirst = marks.entrySet().stream()
                    .sorted(Comparator.comparingLong(entry -> entry.getValue().lastServedMillis()))
                    .map(Map.Entry::getKey)
                    .toList();
            oldestFirst.subList(0, Math.max(0, oldestFirst.size() - MAX_KEYS_PER_VIEWER)).forEach(marks::remove);
        }
    }

    /** How many times each post was served to {@code viewerId}, the last time within {@code window}. */
    public Map<String, Integer> timesServed(UUID viewerId, Duration window) {
        Map<String, Mark> marks = viewerId == null ? null : byViewer.getIfPresent(viewerId);
        if (marks == null || marks.isEmpty()) {
            return Map.of();
        }
        long since = System.currentTimeMillis() - window.toMillis();
        Map<String, Integer> times = new HashMap<>();
        marks.forEach((key, mark) -> {
            if (mark.lastServedMillis() >= since) {
                times.put(key, mark.times());
            }
        });
        return times;
    }
}
