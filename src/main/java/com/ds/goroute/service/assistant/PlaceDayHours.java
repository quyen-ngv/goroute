package com.ds.goroute.service.assistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the catalogue's opening hours (Google's own strings by English weekday: "7:30 – 10:30 AM",
 * "Open 24 hours", "Closed") to tell whether a place is open for a whole visit. Hours that cannot be
 * read say nothing: only hours that are known and do not cover the visit count as closed.
 */
final class PlaceDayHours {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int DAY_MINUTES = 24 * 60;
    private static final Pattern WINDOW = Pattern.compile(
            "(\\d{1,2})(?::(\\d{2}))?\\s*([ap]m)?\\s*(?:-|–|—|to)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*([ap]m)?");

    private PlaceDayHours() {
    }

    static Map<String, List<String>> parse(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            Map<String, List<String>> hours = JSON.readValue(json, new TypeReference<>() {
            });
            return hours == null ? Map.of() : hours;
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    /** False only when the hours of that weekday are known and do not cover start to end. */
    static boolean mayVisit(Map<String, List<String>> hours, DayOfWeek day, LocalTime start, LocalTime end) {
        List<String> windows = day == null ? null : hours.get(day.getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        if (windows == null) return true;
        int from = start.toSecondOfDay() / 60;
        int to = end.toSecondOfDay() / 60;
        boolean known = false;
        for (String window : windows) {
            String text = window == null ? "" : window.replaceAll("[\\s\\u00A0\\u2009\\u202F]+", " ").trim().toLowerCase(Locale.ROOT);
            if (text.isEmpty()) continue;
            if (text.contains("24 hours")) return true;
            if (text.equals("closed")) {
                known = true;
                continue;
            }
            Matcher match = WINDOW.matcher(text);
            if (!match.matches()) return true;
            known = true;
            String openHalf = match.group(3) == null ? match.group(6) : match.group(3);
            String closeHalf = match.group(6) == null ? match.group(3) : match.group(6);
            int opens = minutes(match.group(1), match.group(2), openHalf);
            int closes = minutes(match.group(4), match.group(5), closeHalf);
            if (closes <= opens) closes += DAY_MINUTES;
            if (from >= opens && to <= closes) return true;
        }
        return !known;
    }

    private static int minutes(String hour, String minute, String half) {
        int hours = Integer.parseInt(hour);
        if (half != null) hours = hours % 12 + (half.equals("pm") ? 12 : 0);
        return hours * 60 + (minute == null ? 0 : Integer.parseInt(minute));
    }
}
